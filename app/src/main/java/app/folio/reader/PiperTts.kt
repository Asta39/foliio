package app.folio.reader

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import app.folio.data.voice.InstalledVoice
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.readium.navigator.media.tts.TtsEngine
import org.readium.navigator.media.tts.TtsEngineProvider
import org.readium.r2.navigator.preferences.Configurable
import org.readium.r2.navigator.preferences.PreferencesEditor
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Language
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.tokenizer.DefaultTextContentTokenizer
import org.readium.r2.shared.util.tokenizer.TextUnit
import org.readium.r2.shared.util.tokenizer.Tokenizer

/**
 * Speaks text in one of Folio's natural voices, entirely on the phone.
 *
 * sherpa-onnx runs the Piper voice model (a neural network) and eSpeak NG works out how each
 * word is pronounced, so names and invented words are still spoken. A sentence is turned into
 * sound whole, then played. While it plays the next one is made, so there's no wait between them.
 *
 * Use from one thread at a time; [interrupt] may be called from any thread.
 */
class PiperSpeaker(
    voice: InstalledVoice,
    /** The sentence that follows the given one, when it's known. */
    private val nextAfter: (String) -> String? = { null },
) : AutoCloseable {
    private val tts = OfflineTts(
        config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = voice.model.path,
                    tokens = voice.tokens.path,
                    dataDir = voice.espeakData.path,
                ),
                // Two threads make a sentence in a fraction of the time it takes to say, without
                // heating the phone over a whole book.
                numThreads = 2,
            ),
        ),
    )
    // Not generateWithCallback: its native code looks up the callback's method by exact
    // signature, which Kotlin's lambdas don't have, and takes the whole app down.
    private val ahead = SoundAhead { text, speed -> tts.generate(text = text, speed = speed).samples }
    private val sampleRate = tts.sampleRate()
    private val track = AudioTrack.Builder()
        .setAudioAttributes(ATTRIBUTES)
        .setAudioFormat(
            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
        )
        // Half a second of sound: enough to ride out a busy moment, short enough to stop promptly.
        .setBufferSizeInBytes(
            maxOf(AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT), sampleRate * Float.SIZE_BYTES / 2),
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    /**
     * Says [text] and returns when the last of it has been heard.
     *
     * @param cancelled asked often; once true the sentence is dropped. Call [interrupt] as well,
     *   so a sentence that's waiting on the speaker notices at once.
     * @param onAudible called once, when the first sound is about to play.
     * @return false if it was cut short.
     */
    fun speak(text: String, speed: Float, cancelled: () -> Boolean, onAudible: () -> Unit = {}): Boolean {
        if (cancelled()) return false
        val samples = ahead.sound(text, speed, cancelled) ?: return false
        // At the end of a paragraph Readium may not have split the next one yet, so keep asking.
        var prepared = false
        fun prepareNext() {
            if (!prepared) nextAfter(text)?.let { ahead.prepare(it, speed); prepared = true }
        }
        var written = 0
        track.play()
        onAudible()
        while (written < samples.size && !cancelled()) {
            prepareNext()
            // A pause from interrupt() makes a waiting write return early; start again.
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
            val n = track.write(samples, written, minOf(sampleRate / 5, samples.size - written), AudioTrack.WRITE_BLOCKING)
            if (n <= 0) break
            written += n
        }
        // The last half second is still in the track's buffer: wait for it to be heard.
        var lastHead = -1
        var lastMoved = SystemClock.uptimeMillis()
        while (!cancelled()) {
            prepareNext()
            val head = track.playbackHeadPosition
            if (head >= written) break
            val now = SystemClock.uptimeMillis()
            if (head != lastHead) {
                lastHead = head
                lastMoved = now
            } else if (now - lastMoved > STALLED_MILLIS) break
            Thread.sleep(10)
        }
        track.pause()
        track.flush()
        return !cancelled()
    }

    /** Silences what's playing at once. The sentence itself ends when its `cancelled` says so. */
    fun interrupt() {
        runCatching {
            track.pause()
            track.flush()
        }
    }

    /** Call when nothing is speaking, from the thread that speaks. */
    override fun close() {
        runCatching { track.release() }
        // After a sentence still being made, so the voice isn't freed under it.
        ahead.close { tts.free() }
    }

    companion object {
        val ATTRIBUTES: AudioAttributes =
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

        /** The track has stopped moving (audio was routed away, say): don't wait forever. */
        private const val STALLED_MILLIS = 2_000L
    }
}

data class PiperTtsPreferences(
    override val language: Language? = null,
    val speed: Double? = null,
) : TtsEngine.Preferences<PiperTtsPreferences> {
    override fun plus(other: PiperTtsPreferences) =
        PiperTtsPreferences(language = other.language ?: language, speed = other.speed ?: speed)
}

data class PiperTtsSettings(
    override val language: Language,
    override val overrideContentLanguage: Boolean,
    val speed: Double,
) : TtsEngine.Settings

class PiperTtsPreferencesEditor(initial: PiperTtsPreferences) : PreferencesEditor<PiperTtsPreferences> {
    override var preferences: PiperTtsPreferences = initial
        private set

    override fun clear() {
        preferences = PiperTtsPreferences()
    }
}

/**
 * Readium's Read Aloud, speaking through a [PiperSpeaker] instead of Android's text-to-speech.
 * Readium still chooses the sentences, follows them on the page and owns the media controls;
 * this only says each sentence it's handed and reports when it starts and ends.
 *
 * Readium also asks for the phone's sound (audio focus) and pauses when another app starts playing
 * or headphones are unplugged ([CallPause] covers calls). Don't ask for it here too: the two
 * requests take it from each other, and Read Aloud pauses itself the moment it starts.
 */
class PiperTtsEngine(
    private val speaker: PiperSpeaker,
    private val voice: InstalledVoice,
    initialPreferences: PiperTtsPreferences,
) : TtsEngine<PiperTtsSettings, PiperTtsPreferences, PiperTtsEngine.Error, PiperTtsEngine.Voice>,
    Configurable<PiperTtsSettings, PiperTtsPreferences> {

    class Error(override val message: String) : TtsEngine.Error {
        override val cause: org.readium.r2.shared.util.Error? = null
    }

    data class Voice(override val language: Language) : TtsEngine.Voice

    private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "folio-voice") }
    private val main = Handler(Looper.getMainLooper())
    private var listener: TtsEngine.Listener<Error>? = null

    /** Raised by [stop]: sentences asked for before it are dropped, spoken or not. */
    @Volatile private var generation = 0

    private val _settings = MutableStateFlow(resolve(initialPreferences))
    override val settings: StateFlow<PiperTtsSettings> = _settings.asStateFlow()

    override val voices: Set<Voice> = setOf(Voice(Language(voice.voice.language)))

    override fun submitPreferences(preferences: PiperTtsPreferences) {
        _settings.value = resolve(preferences)
    }

    private fun resolve(preferences: PiperTtsPreferences) = PiperTtsSettings(
        language = preferences.language ?: Language(voice.voice.language),
        overrideContentLanguage = false,
        speed = (preferences.speed ?: 1.0).coerceIn(0.5, 3.0),
    )

    override fun setListener(listener: TtsEngine.Listener<Error>?) {
        this.listener = listener
    }

    override fun speak(requestId: TtsEngine.RequestId, text: String, language: Language?) {
        val mine = generation
        worker.execute {
            if (mine != generation) return@execute report { onFlushed(requestId) }
            val finished = runCatching {
                speaker.speak(text, _settings.value.speed.toFloat(), cancelled = { mine != generation }) { report { onStart(requestId) } }
            }
            report {
                when {
                    finished.isFailure -> onError(requestId, Error("The voice couldn't say this sentence."))
                    finished.getOrThrow() -> onDone(requestId)
                    else -> onInterrupted(requestId)
                }
            }
        }
    }

    override fun stop() {
        generation++
        speaker.interrupt()
    }

    override fun close() {
        stop()
        listener = null
        // After anything still running, so the voice isn't freed under it.
        worker.execute { speaker.close() }
        worker.shutdown()
    }

    private fun report(event: TtsEngine.Listener<Error>.() -> Unit) {
        main.post { listener?.event() }
    }
}

/** Hands Readium a [PiperTtsEngine] for a downloaded voice. */
class PiperTtsEngineProvider(private val voice: InstalledVoice) :
    TtsEngineProvider<PiperTtsSettings, PiperTtsPreferences, PiperTtsPreferencesEditor, PiperTtsEngine.Error, PiperTtsEngine.Voice> {

    private val order = SentenceOrder()

    /** Readium's own sentence splitter, listened to for the order. Pass it to the navigator factory. */
    val tokenizerFactory: (Language?) -> Tokenizer<String, IntRange> =
        { language -> order.noting(DefaultTextContentTokenizer(TextUnit.Sentence, language)) }

    override suspend fun createEngine(
        publication: Publication,
        initialPreferences: PiperTtsPreferences,
    ): Try<PiperTtsEngine, org.readium.r2.shared.util.Error> = withContext(Dispatchers.IO) {
        // Loading the voice reads about 20 MB and can fail outright on a phone type the speech
        // library wasn't built for (an UnsatisfiedLinkError, which isn't an Exception).
        try {
            Try.success(PiperTtsEngine(PiperSpeaker(voice, nextAfter = order::after), voice, initialPreferences))
        } catch (failure: Throwable) {
            Try.failure(PiperTtsEngine.Error("The voice couldn't start: ${failure.message}"))
        }
    }

    override fun createPreferencesEditor(publication: Publication, initialPreferences: PiperTtsPreferences) =
        PiperTtsPreferencesEditor(initialPreferences)

    override fun createEmptyPreferences() = PiperTtsPreferences()

    override fun getPlaybackParameters(settings: PiperTtsSettings) = PlaybackParameters(settings.speed.toFloat())

    override fun updatePlaybackParameters(previousPreferences: PiperTtsPreferences, playbackParameters: PlaybackParameters) =
        previousPreferences.copy(speed = playbackParameters.speed.toDouble())

    @OptIn(UnstableApi::class) // PlaybackException's constructor; Readium's own engine uses it too.
    override fun mapEngineError(error: PiperTtsEngine.Error) =
        PlaybackException(error.message, null, PlaybackException.ERROR_CODE_UNSPECIFIED)
}

/** Plays a sample of a downloaded voice, for Settings. A new sample cuts off the one before. */
class PiperPreview : AutoCloseable {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "folio-voice-preview") }
    @Volatile private var speaker: PiperSpeaker? = null
    @Volatile private var generation = 0

    fun play(voice: InstalledVoice, text: String, speed: Float) {
        stop()
        val mine = generation
        worker.execute {
            speaker?.close()
            speaker = null
            if (mine != generation) return@execute
            // Loading can fail on a phone type the speech library wasn't built for.
            speaker = try { PiperSpeaker(voice) } catch (_: Throwable) { null }
            speaker?.speak(text, speed, cancelled = { mine != generation })
        }
    }

    fun stop() {
        generation++
        speaker?.interrupt()
    }

    override fun close() {
        stop()
        worker.execute {
            speaker?.close()
            speaker = null
        }
        worker.shutdown()
    }
}
