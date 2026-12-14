package app.folio.audio

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** What is loaded in the player, for the screens. */
data class AudioBookInfo(
    val audiobookId: Int,
    val catalogId: Int?,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val chapters: List<AudioChapter>,
)

sealed interface SleepTimer {
    data class At(val endsAt: Long) : SleepTimer
    data object EndOfChapter : SleepTimer
}

data class AudioState(
    val book: AudioBookInfo? = null,
    val index: Int = 0,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val speed: Float = 1f,
    val sleep: SleepTimer? = null,
    val error: String? = null,
) {
    val chapter: AudioChapter? get() = book?.chapters?.getOrNull(index)
}

/**
 * The app's handle on [PlaybackService]: starts books, sends the controls and publishes what's
 * playing. One per process, so the mini player and the full player always agree. Listening
 * positions are saved per recording and picked up again next time.
 */
class AudioPlayer(private val app: Application, private val downloads: AudioDownloads) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = app.getSharedPreferences("audio", Application.MODE_PRIVATE)
    private var controller: MediaController? = null
    private var ticker: Job? = null
    private var sleepJob: Job? = null

    /**
     * Listening time for reading goals: called with the running total as it plays (saved = false),
     * and once it's due to be recorded (saved = true): on pause, and every 10 minutes of a long listen.
     */
    var onListened: ((book: AudioBookInfo, minutes: Double, saved: Boolean) -> Unit)? = null
    /** A recording played through its last chapter. */
    var onFinished: ((book: AudioBookInfo) -> Unit)? = null
    private var listeningSince: Long? = null
    private var listenedMillis = 0L

    private val _state = MutableStateFlow(AudioState(speed = prefs.getFloat("speed", 1f)))
    val state: StateFlow<AudioState> = _state.asStateFlow()

    /** Where this recording was left: chapter index and milliseconds into it. */
    fun savedPosition(audiobookId: Int): Pair<Int, Long>? =
        prefs.getString("pos-$audiobookId", null)?.split(':')?.let { p ->
            val index = p.getOrNull(0)?.toIntOrNull() ?: return null
            index to (p.getOrNull(1)?.toLongOrNull() ?: 0L)
        }

    /** Loads a recording and starts it at [index]/[positionMs] (by default where it was left). */
    fun play(book: AudioBookInfo, index: Int? = null, positionMs: Long? = null) = scope.launch {
        val c = connect() ?: return@launch
        val saved = savedPosition(book.audiobookId)
        val start = (index ?: saved?.first ?: 0).coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
        val at = positionMs ?: saved?.takeIf { it.first == start }?.second ?: 0L
        if (_state.value.book?.audiobookId == book.audiobookId && c.mediaItemCount == book.chapters.size) {
            if (index != null) c.seekTo(start, at)
            c.play()
            return@launch
        }
        saveNow()
        _state.update { it.copy(book = book, index = start, positionMs = at, durationMs = book.chapters.getOrNull(start)?.seconds?.times(1000L) ?: 0, error = null) }
        c.setMediaItems(book.chapters.mapIndexed { i, ch -> ch.toMediaItem(book, i) }, start, at)
        c.setPlaybackSpeed(_state.value.speed)
        c.prepare()
        c.play()
    }

    /**
     * Points the queue at downloaded parts (or back at the web after a download is removed).
     * With [keepCurrent] the part playing now carries on as it is, so a finished download
     * doesn't interrupt it; otherwise everything is rebuilt at the same place.
     */
    fun refreshSources(audiobookId: Int, keepCurrent: Boolean) {
        val c = controller ?: return
        val book = _state.value.book?.takeIf { it.audiobookId == audiobookId } ?: return
        if (c.mediaItemCount != book.chapters.size) return
        if (keepCurrent) {
            val current = c.currentMediaItemIndex
            book.chapters.forEachIndexed { i, ch ->
                val item = ch.toMediaItem(book, i)
                if (c.getMediaItemAt(i).localConfiguration?.uri == item.localConfiguration?.uri) return@forEachIndexed
                if (i != current) {
                    c.replaceMediaItem(i, item)
                } else if (!c.isPlaying) {
                    // The chapter on screen but not playing: switch it to the saved file now, at
                    // the same place, so pressing Play works offline. (One that's playing keeps
                    // streaming rather than stutter; it uses the file from its next play.)
                    val position = c.currentPosition
                    c.replaceMediaItem(i, item)
                    c.seekTo(i, position)
                    c.prepare()
                }
            }
        } else {
            val playing = c.playWhenReady
            c.setMediaItems(book.chapters.mapIndexed { i, ch -> ch.toMediaItem(book, i) }, c.currentMediaItemIndex, c.currentPosition)
            c.prepare()
            c.playWhenReady = playing
        }
    }

    fun toggle() {
        val c = controller ?: return
        when {
            c.isPlaying -> c.pause()
            else -> {
                // After an error (say the network dropped) the player waits to be prepared again.
                if (c.playerError != null || c.playbackState == Player.STATE_IDLE) c.prepare()
                c.play()
            }
        }
    }
    fun pause() { controller?.pause() }
    fun back() { controller?.seekBack() }
    fun forward() { controller?.seekForward() }
    fun seekTo(ms: Long) { controller?.seekTo(ms); _state.update { it.copy(positionMs = ms) } }

    /** Chapter back: to the start of this one first, like a CD player, unless it's just begun. */
    fun previous() {
        val c = controller ?: return
        if (c.currentPosition > 5_000 || !c.hasPreviousMediaItem()) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun next() { controller?.takeIf { it.hasNextMediaItem() }?.seekToNextMediaItem() }
    fun goToChapter(index: Int) { controller?.run { seekTo(index, 0); play() } }

    fun setSpeed(speed: Float) {
        controller?.setPlaybackSpeed(speed)
        prefs.edit { putFloat("speed", speed) }
        _state.update { it.copy(speed = speed) }
    }

    /** Pauses after [minutes], at the end of the chapter (minutes = null, endOfChapter), or never. */
    fun setSleep(minutes: Int?, endOfChapter: Boolean = false) {
        sleepJob?.cancel()
        val timer = when {
            endOfChapter -> SleepTimer.EndOfChapter
            minutes != null -> SleepTimer.At(System.currentTimeMillis() + minutes * 60_000L)
            else -> null
        }
        _state.update { it.copy(sleep = timer) }
        if (timer is SleepTimer.At) {
            sleepJob = scope.launch {
                delay(timer.endsAt - System.currentTimeMillis())
                fadeOutAndPause()
                _state.update { it.copy(sleep = null) }
            }
        }
    }

    /** Stops and unloads the book (the mini player goes away). */
    fun stop() {
        saveNow()
        sleepJob?.cancel()
        controller?.run { stop(); clearMediaItems() }
        _state.update { AudioState(speed = it.speed) }
    }

    private suspend fun fadeOutAndPause() {
        val c = controller ?: return
        for (step in 10 downTo 1) {
            c.volume = step / 10f
            delay(400)
        }
        c.pause()
        c.volume = 1f
    }

    private suspend fun connect(): MediaController? {
        controller?.let { return it }
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        val c = suspendCancellableCoroutine<MediaController?> { cont ->
            future.addListener({ cont.resume(runCatching { future.get() }.getOrNull()) }, ContextCompat.getMainExecutor(app))
            cont.invokeOnCancellation { future.cancel(true) }
        } ?: run {
            _state.update { it.copy(error = "Couldn't start the player.") }
            return null
        }
        c.addListener(listener)
        controller = c
        return c
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(playing = isPlaying) }
            if (isPlaying) {
                listeningSince = SystemClock.elapsedRealtime()
                startTicker()
            } else {
                ticker?.cancel(); refresh(); saveNow()
                stopListening()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update { it.copy(buffering = playbackState == Player.STATE_BUFFERING) }
            if (playbackState == Player.STATE_ENDED) {
                saveNow()
                val s = _state.value
                val book = s.book
                if (book != null && s.index >= book.chapters.lastIndex) onFinished?.invoke(book)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val c = controller ?: return
            // "End of chapter": the next chapter started by itself, so stop at its very beginning.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && _state.value.sleep == SleepTimer.EndOfChapter) {
                c.pause()
                _state.update { it.copy(sleep = null) }
            }
            _state.update { it.copy(index = c.currentMediaItemIndex, positionMs = 0, error = null) }
            saveNow()
        }

        override fun onPlayerError(error: PlaybackException) {
            val message = if (error.errorCode in PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED..PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT) {
                "No connection. Download this book to listen offline."
            } else {
                "This chapter couldn't be played (${error.errorCodeName})."
            }
            _state.update { it.copy(error = message, playing = false) }
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            var n = 0
            while (isActive) {
                refresh()
                if (++n % 20 == 0) saveNow() // every 10 seconds
                if (n % 30 == 0) reportListening() // every 15 seconds
                delay(500)
            }
        }
    }

    private fun listenedNow(): Long = listenedMillis + (listeningSince?.let { SystemClock.elapsedRealtime() - it } ?: 0L)

    private fun reportListening() {
        val book = _state.value.book ?: return
        if (listenedNow() >= LISTEN_SAVE_MS) return stopListening(continuing = true)
        onListened?.invoke(book, listenedNow() / 60_000.0, false)
    }

    /** Records the listening so far (half a minute or more; less waits for the next stretch). */
    private fun stopListening(continuing: Boolean = false) {
        val total = listenedNow()
        listeningSince = if (continuing) SystemClock.elapsedRealtime() else null
        val book = _state.value.book ?: return
        if (total >= 30_000L) {
            listenedMillis = 0
            onListened?.invoke(book, total / 60_000.0, true)
        } else {
            listenedMillis = total
            onListened?.invoke(book, 0.0, false)
        }
    }

    private fun refresh() {
        val c = controller ?: return
        _state.update {
            it.copy(
                index = c.currentMediaItemIndex,
                positionMs = c.currentPosition.coerceAtLeast(0),
                durationMs = c.duration.takeIf { d -> d > 0 } ?: (it.chapter?.seconds?.times(1000L) ?: 0),
            )
        }
    }

    private fun saveNow() {
        val s = _state.value
        val book = s.book ?: return
        val c = controller
        val index = c?.currentMediaItemIndex ?: s.index
        val position = c?.currentPosition ?: s.positionMs
        prefs.edit { putString("pos-${book.audiobookId}", "$index:${position.coerceAtLeast(0)}") }
    }

    private fun AudioChapter.toMediaItem(book: AudioBookInfo, i: Int) = MediaItem.Builder()
        .setMediaId("${book.audiobookId}/$i")
        .setUri(downloads.localFile(book.audiobookId, this)?.let(Uri::fromFile) ?: Uri.parse(url))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(book.author)
                .setAlbumTitle(book.title)
                .setTrackNumber(i + 1)
                .setTotalTrackCount(book.chapters.size)
                .setArtworkUri(book.coverUrl?.let(Uri::parse))
                .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER)
                .build(),
        )
        .build()

    companion object {
        const val BACK_MS = 15_000L
        const val FORWARD_MS = 30_000L
        private const val LISTEN_SAVE_MS = 10 * 60_000L
    }
}
