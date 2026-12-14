package app.folio.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import app.folio.BuildConfig
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray

/** A published version of Folio that can be installed over this one. */
data class AppRelease(
    /** "0.2.0" */
    val version: String,
    val notes: String,
    val pageUrl: String,
    val apkUrl: String,
    val apkSize: Long,
)

/** Settings → Updates, from tapping Check for Updates to handing the APK to Android's installer. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val progress: Float) : UpdateState
    data class Ready(val release: AppRelease, val apk: File) : UpdateState
    /** Android needs the reader to let Folio install apps, once. */
    data class NeedsPermission(val release: AppRelease, val apk: File) : UpdateState
    data class Failed(val message: String, val release: AppRelease? = null) : UpdateState
}

/**
 * Folio updates itself from this repository's GitHub releases, for people who installed it from
 * an APK or an open-source store rather than Google Play. Nothing is checked until the reader
 * taps Check for Updates. Android's own installer does the install: it updates Folio in place,
 * keeping books, places and settings, but only when the new APK is signed with the same key.
 */
class AppUpdates(private val app: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var job: Job? = null

    private val dir get() = File(app.cacheDir, "updates")

    fun check() {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = UpdateState.Checking
            dir.deleteRecursively()
            _state.value = runCatching { Http.get(BuildConfig.RELEASES_URL) { it.reader().readText() } }
                .map { newest(parse(it), BuildConfig.VERSION_NAME) }
                .fold(
                    onSuccess = { it?.let(UpdateState::Available) ?: UpdateState.UpToDate },
                    onFailure = { UpdateState.Failed("Couldn't reach GitHub to check. Check your connection and try again.") },
                )
        }
    }

    fun download(release: AppRelease) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = UpdateState.Downloading(release, 0f)
            dir.deleteRecursively()
            dir.mkdirs()
            val apk = File(dir, "folio-${release.version}.apk")
            _state.value = runCatching { Http.download(release.apkUrl, apk) { _state.value = UpdateState.Downloading(release, it) } }
                .fold(
                    onSuccess = { problemWith(apk)?.let { UpdateState.Failed(it, release) } ?: UpdateState.Ready(release, apk) },
                    onFailure = { UpdateState.Failed("The download didn't finish. Check your connection and try again.", release) },
                )
        }
    }

    /** Opens Android's installer, or first its "install unknown apps" switch for Folio. */
    fun install(context: Context) {
        val (release, apk) = when (val s = _state.value) {
            is UpdateState.Ready -> s.release to s.apk
            is UpdateState.NeedsPermission -> s.release to s.apk
            else -> return
        }
        if (!apk.exists()) {
            _state.value = UpdateState.Available(release)
            return
        }
        if (!app.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsPermission(release, apk)
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${app.packageName}".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        _state.value = UpdateState.Ready(release, apk)
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.share", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * Why Android would refuse [apk] as an update, in words, or null if it should install: it must
     * be Folio, a newer build, and signed with the key this copy was signed with.
     */
    private fun problemWith(apk: File): String? {
        val pm = app.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0
        val incoming = pm.getPackageArchiveInfo(apk.path, flags)
            ?: return "That download isn't an app Android can install. Try again later."
        if (incoming.packageName != app.packageName) return "That download isn't Folio, so it wasn't installed."
        val installed = pm.getPackageInfo(app.packageName, flags)
        if (PackageInfoCompat.getLongVersionCode(incoming) <= PackageInfoCompat.getLongVersionCode(installed)) {
            return "That download isn't newer than the Folio on this phone."
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val mine = signers(installed, history = true)
            val theirs = signers(incoming, history = false)
            if (mine.isNotEmpty() && theirs.isNotEmpty() && theirs.none { it in mine }) {
                return "This update is signed with a different key from the Folio on this phone, so Android can't install it " +
                    "over it. That happens with test builds: install the new version from the release page instead."
            }
        }
        return null
    }

    private fun signers(info: PackageInfo, history: Boolean): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return emptySet()
        val signing = info.signingInfo ?: return emptySet()
        val all = if (history && !signing.hasMultipleSigners()) signing.signingCertificateHistory else signing.apkContentsSigners
        return all.orEmpty().map { it.toCharsString() }.toSet()
    }

    companion object {
        private val VERSION_TAG = Regex("""^[vV]?(\d+(?:\.\d+){0,2})$""")

        /**
         * Releases Folio can update to: published, not pre-releases, tagged with a version ("v0.2.0")
         * and carrying an APK. The weekly catalog snapshot (tag catalog-latest) is skipped.
         */
        fun parse(json: String): List<AppRelease> {
            val array = JSONArray(json)
            return (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                if (o.optBoolean("draft") || o.optBoolean("prerelease")) return@mapNotNull null
                val version = VERSION_TAG.find(o.optString("tag_name").trim())?.groupValues?.get(1) ?: return@mapNotNull null
                val assets = o.optJSONArray("assets") ?: JSONArray()
                val apks = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                    .filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
                // One APK per release is the plan; if there are several, prefer a universal build.
                val apk = apks.firstOrNull { a -> listOf("arm", "x86").none { a.optString("name").contains(it, ignoreCase = true) } }
                    ?: apks.firstOrNull()
                    ?: return@mapNotNull null
                AppRelease(
                    version = version,
                    notes = o.optString("body").trim(),
                    pageUrl = o.optString("html_url"),
                    apkUrl = apk.optString("browser_download_url"),
                    apkSize = apk.optLong("size"),
                )
            }
        }

        /** The newest of [releases] if it's newer than [current], else null. */
        fun newest(releases: List<AppRelease>, current: String): AppRelease? =
            releases.filter { isNewer(it.version, current) }
                .maxWithOrNull { a, b -> if (isNewer(a.version, b.version)) 1 else if (isNewer(b.version, a.version)) -1 else 0 }

        /** True when [latest] ("0.10.0") is newer than [current] ("0.9.2"). */
        fun isNewer(latest: String, current: String): Boolean {
            fun parts(v: String) = v.removePrefix("v").removePrefix("V").split('.', '-', '+').take(3).map { it.toIntOrNull() ?: 0 }
            val a = parts(latest)
            val b = parts(current)
            for (i in 0 until 3) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }

        /** Release notes as plain text for a footnote: Markdown marks dropped, at most [max] characters. */
        fun plainNotes(markdown: String, max: Int = 400): String {
            val text = markdown.lines()
                .map { it.trim().replace(Regex("^#+\\s*"), "").replace(Regex("^[-*]\\s+"), "• ").replace("**", "").replace("`", "") }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
            return if (text.length <= max) text else text.take(max).substringBeforeLast(' ') + "…"
        }
    }
}
