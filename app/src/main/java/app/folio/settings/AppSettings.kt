package app.folio.settings

import android.app.Application
import android.app.UiModeManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Light, Dark, or whatever the phone is set to. */
enum class Appearance(val label: String) { Light("Light"), Dark("Dark"), System("System") }

/**
 * App-wide settings: the appearance and the photo at the top of Home. Reader settings stay with
 * the reader (the Aa sheet) and goal targets with the goals; [app.folio.AppContainer.resetPreferences]
 * resets all of them together.
 */
class AppSettings(private val app: Application) {
    private val prefs = app.getSharedPreferences("app", Application.MODE_PRIVATE)
    /** Kept in its own folder so backups can include it by name. */
    private val bannerDir = File(app.filesDir, BANNER_DIR)

    private val _appearance = MutableStateFlow(
        Appearance.entries.getOrElse(prefs.getInt("appearance", Appearance.System.ordinal)) { Appearance.System },
    )
    val appearance: StateFlow<Appearance> = _appearance.asStateFlow()

    private val _banner = MutableStateFlow(prefs.getString("banner", null)?.takeIf { File(it).exists() })
    /** The Home banner's file, or null for none. A new file name each time, so image caches never show the old one. */
    val banner: StateFlow<String?> = _banner.asStateFlow()

    private val _wifiOnly = MutableStateFlow(prefs.getBoolean("wifiOnly", true))
    /** Audiobook downloads wait for Wi-Fi by default; the download dialog starts with this. */
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    fun setWifiOnly(on: Boolean) {
        prefs.edit { putBoolean("wifiOnly", on) }
        _wifiOnly.value = on
    }

    init {
        // The system forgets an app's own night mode when data is restored to a new phone.
        applyNightMode(_appearance.value)
    }

    fun setAppearance(appearance: Appearance) {
        prefs.edit { putInt("appearance", appearance.ordinal) }
        _appearance.value = appearance
        applyNightMode(appearance)
    }

    /**
     * On Android 12 and later, tell the system too, so the launch screen, dialogs and the system
     * bars match from the first frame. Earlier versions follow the Compose theme only.
     */
    private fun applyNightMode(appearance: Appearance) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        app.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
            when (appearance) {
                Appearance.Light -> UiModeManager.MODE_NIGHT_NO
                Appearance.Dark -> UiModeManager.MODE_NIGHT_YES
                Appearance.System -> UiModeManager.MODE_NIGHT_AUTO
            },
        )
    }

    /**
     * Copies the chosen photo into the app, upright and no larger than [BANNER_MAX_EDGE] pixels on
     * its long side: big enough for a tablet, small enough to back up and scroll smoothly.
     */
    suspend fun setBanner(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeUpright(uri) ?: error("Couldn't open that photo. Try another one.")
            bannerDir.mkdirs()
            val file = File(bannerDir, "home-${System.currentTimeMillis()}.jpg")
            try {
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)) { "Couldn't save that photo." } }
            } finally {
                bitmap.recycle()
            }
            prefs.edit { putString("banner", file.path) }
            _banner.value = file.path
            bannerDir.listFiles()?.filter { it != file }?.forEach { it.delete() }
            file.path
        }
    }

    fun removeBanner() {
        prefs.edit { remove("banner") }
        _banner.value = null
        bannerDir.listFiles()?.forEach { it.delete() }
    }

    /** Back to System appearance and no banner. */
    fun reset() {
        removeBanner()
        setAppearance(Appearance.System)
        setWifiOnly(true)
    }

    private fun decodeUpright(uri: Uri): Bitmap? {
        val resolver = app.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder applies the photo's EXIF rotation itself, and reads HEIC.
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val (w, h) = info.size.width to info.size.height
                val scale = bannerScale(w, h)
                if (scale < 1f) decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = bannerSampleSize(bounds.outWidth, bounds.outHeight) }
        val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val degrees = resolver.openInputStream(uri)?.use { exifRotation(ExifInterface(it)) } ?: 0
        if (degrees == 0) return raw
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
            .also { if (it !== raw) raw.recycle() }
    }

    private fun exifRotation(exif: ExifInterface): Int =
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }

    companion object {
        const val BANNER_DIR = "banner"
        const val BANNER_MAX_EDGE = 2048
    }
}

/** How much to shrink a [width] × [height] photo so its long side fits [maxEdge]; never enlarges. */
internal fun bannerScale(width: Int, height: Int, maxEdge: Int = AppSettings.BANNER_MAX_EDGE): Float =
    (maxEdge.toFloat() / max(width, height).coerceAtLeast(1)).coerceAtMost(1f)

/** The largest power-of-two sample size that keeps the long side at least [maxEdge] (BitmapFactory only halves). */
internal fun bannerSampleSize(width: Int, height: Int, maxEdge: Int = AppSettings.BANNER_MAX_EDGE): Int {
    val long = max(width, height)
    var sample = 1
    while (long / (sample * 2) >= maxEdge) sample *= 2
    return sample
}
