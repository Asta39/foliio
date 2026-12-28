package app.folio.reader

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.speech.tts.TextToSpeech
import androidx.core.content.edit
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.readium.navigator.media.tts.android.AndroidTtsEngine
import org.readium.r2.shared.util.Language

/** A voice as the phone's text-to-speech engine reports it, as plain data. */
data class VoiceInfo(
    val name: String,
    val locale: Locale,
    val needsInternet: Boolean,
    /** False for voices the engine lists but hasn't downloaded yet. */
    val installed: Boolean,
)

/** One row in the voice picker. */
data class VoiceChoice(
    val name: String,
    /** "Voice 1", "Voice 2"… within its region; engines give voices code names, not human ones. */
    val label: String,
    /** The language and region, as the phone names them: "English (United Kingdom)". */
    val region: String,
    val needsInternet: Boolean,
    val installed: Boolean,
) {
    val title: String get() = "$region · $label"
}

/**
 * The voices for one language, grouped by region with the phone's own region first.
 * Engines often list a voice twice, on the phone and online ("…-local", "…-network"): it's shown
 * once, as the version that works without internet when there is one.
 */
fun voiceChoices(voices: List<VoiceInfo>, language: String, display: Locale = Locale.getDefault()): List<VoiceChoice> {
    val best = voices
        .filter { it.locale.language == language }
        .groupBy { it.name.removeSuffix("-local").removeSuffix("-network") }
        .map { (_, same) -> same.minBy { (if (it.installed) 0 else 2) + (if (it.needsInternet) 1 else 0) } }
    val byRegion = best.groupBy { it.locale.country }
    val regions = byRegion.keys.sortedWith(
        compareBy<String> { it != display.country }.thenBy { Locale(language, it).getDisplayName(display) },
    )
    return regions.flatMap { country ->
        // Voices on the phone first, so they're numbered 1, 2, 3 without gaps.
        byRegion.getValue(country).sortedWith(compareBy<VoiceInfo> { !it.installed }.thenBy { it.name }).mapIndexed { i, v ->
            VoiceChoice(v.name, "Voice ${i + 1}", v.locale.getDisplayName(display), v.needsInternet, v.installed)
        }
    }
}

/** Languages that have at least one voice, the phone's language first, then by name. */
fun voiceLanguages(voices: List<VoiceInfo>, display: Locale = Locale.getDefault()): List<String> =
    voices.map { it.locale.language }.filter { it.isNotEmpty() }.distinct()
        .sortedWith(compareBy<String> { it != display.language }.thenBy { Locale(it).getDisplayLanguage(display) })

/** Something short to say when a voice is chosen, in the voice's own language where we have it. */
fun voiceSample(language: String): String = when (language) {
    "en" -> "This is how your books will sound."
    "fr" -> "Voici comment vos livres sonneront."
    "de" -> "So werden Ihre Bücher klingen."
    "es" -> "Así sonarán tus libros."
    "it" -> "Ecco come suoneranno i tuoi libri."
    "pt" -> "É assim que os seus livros vão soar."
    "nl" -> "Zo klinken je boeken."
    else -> Locale(language).let { it.getDisplayLanguage(it) }
}

/**
 * The voice chosen for each language, kept with the reader settings (so Reset Preferences puts
 * Read Aloud back on the phone's default voice). No entry means Automatic.
 */
object ReadAloudVoices {
    private const val NAME = "ttsVoice-"
    private const val LABEL = "ttsVoiceLabel-"

    fun chosen(prefs: SharedPreferences, language: String): String? = prefs.getString(NAME + language, null)

    fun label(prefs: SharedPreferences, language: String): String? = prefs.getString(LABEL + language, null)

    fun choose(prefs: SharedPreferences, language: String, choice: VoiceChoice?) = prefs.edit {
        if (choice == null) {
            remove(NAME + language)
            remove(LABEL + language)
        } else {
            putString(NAME + language, choice.name)
            putString(LABEL + language, choice.title)
        }
    }

    /** For Readium, which looks a book's language up with and then without its region. */
    fun forReadium(prefs: SharedPreferences): Map<Language, AndroidTtsEngine.Voice.Id> =
        prefs.all.mapNotNull { (key, value) ->
            if (key.startsWith(NAME) && value is String) Language(key.removePrefix(NAME)) to AndroidTtsEngine.Voice.Id(value) else null
        }.toMap()
}

/**
 * The phone's text-to-speech engine, opened for the voice picker: lists voices and plays samples.
 * Call [close] when the picker goes away.
 */
class VoiceLibrary(context: Context) {
    private val app = context.applicationContext
    private val _voices = MutableStateFlow<List<VoiceInfo>?>(null)
    /** Null until the engine is ready; empty if there's no engine or it has no voices. */
    val voices: StateFlow<List<VoiceInfo>?> = _voices.asStateFlow()
    private var ready = false
    private var tts: TextToSpeech? = TextToSpeech(app) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) refresh() else _voices.value = emptyList()
    }

    /** The engine's package, for its own download screen. */
    val engine: String? get() = tts?.defaultEngine

    /** Reads the list again, e.g. after coming back from downloading voices. */
    fun refresh() {
        val engine = tts ?: return
        if (!ready) return
        _voices.value = runCatching {
            engine.voices.orEmpty().map { v ->
                VoiceInfo(
                    name = v.name,
                    locale = v.locale,
                    needsInternet = v.isNetworkConnectionRequired,
                    installed = TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features.orEmpty(),
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Says a short line in [name], or the phone's default voice for [language] when null. */
    fun preview(name: String?, language: String, speed: Float) {
        val engine = tts ?: return
        if (!ready) return
        val voice = name?.let { n -> engine.voices?.firstOrNull { it.name == n } }
        if (voice != null) engine.voice = voice else engine.language = Locale(language)
        engine.setSpeechRate(speed)
        engine.speak(voiceSample(language), TextToSpeech.QUEUE_FLUSH, null, "folio-voice-preview")
    }

    /** Cuts a sample short, when another voice starts its own. */
    fun stopPreview() {
        tts?.stop()
    }

    fun close() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    companion object {
        /** The engine's own screen for downloading voices, or Android's text-to-speech settings. */
        fun downloadIntents(engine: String?): List<Intent> = listOfNotNull(
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply { engine?.let { setPackage(it) } },
            Intent("com.android.settings.TTS_SETTINGS"),
        ).map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }
}
