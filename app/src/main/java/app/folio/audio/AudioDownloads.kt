package app.folio.audio

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.folio.FolioApp
import app.folio.R
import app.folio.data.Http
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** How much of a recording is on the phone. */
data class DownloadStatus(
    val downloaded: Set<Int> = emptySet(),
    val total: Int = 0,
    val running: Boolean = false,
    /** Queued until the phone is on Wi-Fi (or any network). */
    val waiting: Boolean = false,
    /** 0–1 through the part being fetched now. */
    val partFraction: Float = 0f,
    val failed: Boolean = false,
    val bytesOnPhone: Long = 0,
) {
    val complete: Boolean get() = total > 0 && downloaded.size >= total
    val fraction: Float get() = if (total == 0) 0f else ((downloaded.size + partFraction) / total).coerceIn(0f, 1f)
}

/**
 * Saves LibriVox recordings for listening offline: each part as its own MP3 in the app's
 * private storage, named after the file on the Internet Archive so a changed chapter list
 * never plays the wrong part. Downloads run in WorkManager, so they survive the app closing.
 */
class AudioDownloads(private val app: Application) {
    private val root = File(app.filesDir, "audiobooks")
    private val work = WorkManager.getInstance(app)
    /** Bumped when files are deleted, so the status flows recount. */
    private val changes = MutableStateFlow(0)

    fun dir(audiobookId: Int) = File(root, audiobookId.toString())

    fun file(audiobookId: Int, chapter: AudioChapter) = File(dir(audiobookId), fileName(chapter.url))

    /** The saved copy of a part, if it has finished downloading. */
    fun localFile(audiobookId: Int, chapter: AudioChapter): File? = file(audiobookId, chapter).takeIf { it.isFile }

    fun status(audiobookId: Int, chapters: List<AudioChapter>): Flow<DownloadStatus> =
        combine(work.getWorkInfosForUniqueWorkFlow(workName(audiobookId)), changes) { infos, _ -> infos }
            .map { infos ->
                val info = infos.firstOrNull { !it.state.isFinished } ?: infos.lastOrNull()
                val files = chapters.mapIndexedNotNull { i, ch -> localFile(audiobookId, ch)?.let { i to it.length() } }
                DownloadStatus(
                    downloaded = files.map { it.first }.toSet(),
                    total = chapters.size,
                    running = info?.state == WorkInfo.State.RUNNING,
                    waiting = info?.state == WorkInfo.State.ENQUEUED || info?.state == WorkInfo.State.BLOCKED,
                    partFraction = if (info?.state == WorkInfo.State.RUNNING) info.progress.getFloat(KEY_PART, 0f) else 0f,
                    failed = info?.state == WorkInfo.State.FAILED,
                    bytesOnPhone = files.sumOf { it.second },
                )
            }
            .flowOn(Dispatchers.IO)

    /** Queues the whole recording. [wifiOnly] waits for an unmetered network. */
    fun start(audiobookId: Int, title: String, rssUrl: String, wifiOnly: Boolean) {
        val request = OneTimeWorkRequestBuilder<AudioDownloadWorker>()
            .setInputData(workDataOf(KEY_ID to audiobookId, KEY_TITLE to title, KEY_RSS to rssUrl))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .addTag(TAG)
            .build()
        work.enqueueUniqueWork(workName(audiobookId), ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(audiobookId: Int) {
        work.cancelUniqueWork(workName(audiobookId))
    }

    /** Cancels any download and deletes every saved part. */
    fun remove(audiobookId: Int) {
        cancel(audiobookId)
        dir(audiobookId).deleteRecursively()
        changes.value++
    }

    /** Space taken by every downloaded recording, for Settings. */
    fun totalBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Settings → Remove All Downloads: stops any download and deletes every recording. */
    fun removeAll() {
        root.listFiles()?.forEach { dir -> dir.name.toIntOrNull()?.let(::cancel) }
        root.deleteRecursively()
        changes.value++
    }

    internal fun notifyChanged() { changes.value++ }

    companion object {
        const val TAG = "audio-download"
        const val KEY_ID = "id"
        const val KEY_TITLE = "title"
        const val KEY_RSS = "rss"
        const val KEY_PART = "part"
        const val KEY_DONE = "done"
        const val CHANNEL = "downloads"

        /** LibriVox MP3s are 64 kbit/s: about 8 KB per second of audio. */
        fun estimateBytes(chapters: List<AudioChapter>) = chapters.sumOf { it.seconds.toLong() } * 8_000L

        fun workName(audiobookId: Int) = "audio-download-$audiobookId"

        fun fileName(url: String): String {
            val last = url.substringBefore('?').substringAfterLast('/')
            val safe = last.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(120)
            return safe.ifEmpty { "part-${url.hashCode().toUInt()}.mp3" }
        }
    }
}

class AudioDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as FolioApp
        val downloads = app.container.audioDownloads
        val id = inputData.getInt(AudioDownloads.KEY_ID, -1).takeIf { it >= 0 } ?: return Result.failure()
        val title = inputData.getString(AudioDownloads.KEY_TITLE).orEmpty()
        val rss = inputData.getString(AudioDownloads.KEY_RSS) ?: return Result.failure()

        val chapters = runCatching { LibriVoxFeed.chapters(rss, app.container.audioCacheDir, id) }
            .getOrElse { return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure() }
        if (chapters.isEmpty()) return Result.failure()
        downloads.dir(id).mkdirs()

        // A long book takes longer than WorkManager's ten-minute limit, so run as a foreground
        // service with a progress notification. Android may refuse this while the app is in the
        // background; the work then carries on and picks up where it stopped if it's cut short.
        runCatching { setForeground(foregroundInfo(title, 0, chapters.size, 0f)) }

        chapters.forEachIndexed { i, chapter ->
            val target = downloads.file(id, chapter)
            if (target.isFile) return@forEachIndexed
            var last = 0L
            val ok = runCatching {
                Http.download(chapter.url, target) { f ->
                    val now = System.currentTimeMillis()
                    if (now - last > 700) {
                        last = now
                        setProgressAsync(workDataOf(AudioDownloads.KEY_PART to f, AudioDownloads.KEY_DONE to i))
                        runCatching { notify(title, i, chapters.size, f) }
                    }
                }
            }.isSuccess
            downloads.notifyChanged()
            if (!ok) return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
        downloads.notifyChanged()
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(inputData.getString(AudioDownloads.KEY_TITLE).orEmpty(), 0, 0, 0f)

    private fun notification(title: String, done: Int, total: Int, part: Float) =
        NotificationCompat.Builder(applicationContext, AudioDownloads.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("Downloading $title")
            .setContentText(if (total > 0) "Part ${done + 1} of $total" else "Starting…")
            .setProgress(1000, if (total > 0) (((done + part) / total) * 1000).toInt() else 0, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, "Cancel", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()

    private fun foregroundInfo(title: String, done: Int, total: Int, part: Float): ForegroundInfo {
        ensureChannel()
        val n = notification(title, done, total, part)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, n)
        }
    }

    private fun notify(title: String, done: Int, total: Int, part: Float) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification(title, done, total, part))
    }

    private fun ensureChannel() {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(AudioDownloads.CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(AudioDownloads.CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private companion object {
        const val NOTIFICATION_ID = 2001
        const val MAX_ATTEMPTS = 5
    }
}
