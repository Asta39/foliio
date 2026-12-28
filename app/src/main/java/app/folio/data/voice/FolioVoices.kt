package app.folio.data.voice

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.folio.BuildConfig
import app.folio.data.Http
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A natural voice for Read Aloud that runs on the phone: a Piper voice, downloaded once.
 *
 * Both voices were trained by Bryce Beattie for Piper on public-domain recordings: the LJ Speech
 * dataset and LibriVox (their MODEL_CARD files say so and travel with them), so Folio may ship
 * them. Many other Piper voices
 * were trained on recordings licensed for research only: check a voice's MODEL_CARD before
 * adding it here.
 */
enum class FolioVoice(
    /** The file name on the release and the folder on the phone. Never rename: it's in preferences. */
    val id: String,
    val label: String,
    /** The language the voice speaks, as an ISO 639 code. */
    val language: String,
    val bytes: Long,
    val sha256: String,
) {
    American("en_US-ljspeech-medium", "Natural American Voice", "en", 13_510_762, "7258fbc9cf7582d12641830736677b469366b0424d7858b69557e49c9c3fd961"),
    British("en_GB-cori-medium", "Natural British Voice", "en", 13_157_494, "3532f04d365e60d5854b44e351b0d8af5a16ed5fdeefad3eb00d7a3c58c352e8");

    companion object {
        fun byId(id: String?): FolioVoice? = entries.firstOrNull { it.id == id }
    }
}

/**
 * eSpeak NG's pronunciation data, which every Piper voice needs to turn words into sounds. It's
 * shared, so it downloads with the first voice only. GPL-3.0-or-later; the licence is in its zip
 * and stays beside the data on the phone (COPYING).
 */
internal object EspeakData {
    const val FILE = "espeak-ng-data"
    const val BYTES = 8_992_575L
    const val SHA256 = "aab4debf71a8e12dabc27d7e88a63e5907289771e0a1f13045e0c7556e8eea7e"
}

/** A voice that's on the phone, as the files the speech library asks for. */
data class InstalledVoice(val voice: FolioVoice, val model: File, val tokens: File, val espeakData: File)

sealed interface VoiceState {
    data object NotDownloaded : VoiceState
    data class Downloading(val progress: Float) : VoiceState
    data object Ready : VoiceState
    data class Failed(val message: String) : VoiceState
}

/**
 * Downloads, keeps and removes Folio's voices (filesDir/voices), and remembers which one Read
 * Aloud uses. The folder isn't in any backup: a voice downloads again in seconds.
 */
class FolioVoices(app: Context, private val scope: CoroutineScope, private val prefs: SharedPreferences) {
    private val root = File(app.filesDir, "voices")
    private val jobs = mutableMapOf<FolioVoice, Job>()
    private val oneAtATime = Mutex()

    private val _states = MutableStateFlow(FolioVoice.entries.associateWith { if (installed(it) != null) VoiceState.Ready else VoiceState.NotDownloaded })
    val states: StateFlow<Map<FolioVoice, VoiceState>> = _states.asStateFlow()

    private val _chosen = MutableStateFlow(FolioVoice.byId(prefs.getString(CHOSEN, null))?.takeIf { installed(it) != null })
    /** The voice Read Aloud uses for books in its language; null means the phone's own voice. */
    val chosen: StateFlow<FolioVoice?> = _chosen.asStateFlow()

    fun choose(voice: FolioVoice?) {
        prefs.edit { if (voice == null) remove(CHOSEN) else putString(CHOSEN, voice.id) }
        _chosen.value = voice
    }

    /** The chosen voice, if it reads [bookLanguage]. A book that doesn't say gets the benefit of the doubt. */
    fun voiceFor(bookLanguage: String?): InstalledVoice? {
        val voice = _chosen.value ?: return null
        return if (speaks(voice, bookLanguage)) installed(voice) else null
    }

    fun installed(voice: FolioVoice): InstalledVoice? {
        val folder = File(root, voice.id)
        val installed = InstalledVoice(voice, File(folder, "model.onnx"), File(folder, "tokens.txt"), File(root, EspeakData.FILE))
        return installed.takeIf { it.model.isFile && it.tokens.isFile && File(it.espeakData, "phontab").isFile }
    }

    /** What tapping Download fetches: the voice, plus the shared pronunciation data the first time. */
    fun downloadBytes(voice: FolioVoice): Long =
        voice.bytes + if (File(root, EspeakData.FILE + "/phontab").isFile) 0 else EspeakData.BYTES

    fun download(voice: FolioVoice) {
        if (jobs[voice]?.isActive == true || installed(voice) != null) return
        set(voice, VoiceState.Downloading(0f))
        jobs[voice] = scope.launch(Dispatchers.IO) {
            // One at a time: two voices started together would both fetch the shared data.
            val ready = oneAtATime.withLock {
                try {
                    root.mkdirs()
                    val total = downloadBytes(voice).toFloat()
                    var done = 0L
                    if (!File(root, EspeakData.FILE + "/phontab").isFile) {
                        fetch(EspeakData.FILE, EspeakData.SHA256, File(root, EspeakData.FILE)) { set(voice, VoiceState.Downloading(it * EspeakData.BYTES / total)) }
                        done = EspeakData.BYTES
                    }
                    fetch(voice.id, voice.sha256, File(root, voice.id)) { set(voice, VoiceState.Downloading((done + it * voice.bytes) / total)) }
                    installed(voice) != null
                } catch (stopped: CancellationException) {
                    throw stopped // Remove Natural Voices during a download: not a failure.
                } catch (_: Exception) {
                    false
                }
            }
            set(
                voice,
                if (ready) VoiceState.Ready
                else VoiceState.Failed("The voice didn't finish downloading. Check your connection and try again."),
            )
        }
    }

    /** Removes every downloaded voice and the shared data, and goes back to the phone's voice. */
    fun removeAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        choose(null)
        root.deleteRecursively()
        _states.value = FolioVoice.entries.associateWith { VoiceState.NotDownloaded }
    }

    /** Bytes the downloaded voices take on the phone. */
    fun bytesOnPhone(): Long = root.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    private fun set(voice: FolioVoice, state: VoiceState) = _states.update { it + (voice to state) }

    /** Downloads [name].zip, checks it against [sha256], and unpacks it into [into]. */
    private suspend fun fetch(name: String, sha256: String, into: File, onProgress: (Float) -> Unit) {
        val zip = File(root, "$name.zip")
        try {
            Http.download(BuildConfig.VOICES_URL + "$name.zip", zip, onProgress)
            check(sha256(zip) == sha256) { "$name.zip isn't the file Folio expects." }
            val staging = File(root, "$name.unpacking").apply { deleteRecursively() }
            zip.inputStream().use { unzip(it, staging) }
            into.deleteRecursively()
            check(staging.renameTo(into)) { "Couldn't save $name." }
        } finally {
            zip.delete()
        }
    }

    companion object {
        private const val CHOSEN = "ttsFolioVoice"

        /** Whether [voice] should read a book in [bookLanguage] ("en", "en-GB", null when unknown). */
        fun speaks(voice: FolioVoice, bookLanguage: String?): Boolean {
            val code = bookLanguage?.substringBefore('-')?.substringBefore('_')?.lowercase()
            return code.isNullOrBlank() || code == voice.language || (voice.language == "en" && code == "eng")
        }

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /** Unpacks a zip into [target], refusing entries that would land outside it. */
        fun unzip(input: InputStream, target: File) {
            val base = target.canonicalFile
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val out = File(base, entry.name).canonicalFile
                    check(out.path.startsWith(base.path + File.separator)) { "Unsafe path in zip: ${entry.name}" }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
        }
    }
}
