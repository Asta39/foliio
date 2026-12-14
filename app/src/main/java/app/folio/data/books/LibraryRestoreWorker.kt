package app.folio.data.books

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.folio.FolioApp
import app.folio.widget.ContinueReadingWidget

/**
 * Puts a restored library back together. Android's cloud backup brings the library list,
 * places and highlights to a new phone but not the books or covers (they'd break its 25 MB
 * limit), so this downloads Project Gutenberg books again and remakes missing covers. It
 * waits for Wi-Fi; a book opened before then downloads on the spot instead.
 */
class LibraryRestoreWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val books = (applicationContext as FolioApp).container.books
        var failed = 0
        for (book in books.needingRepair()) {
            books.ensureFile(book).onFailure {
                failed++
                Log.w(TAG, "Couldn't restore ${book.title}", it)
            }
        }
        ContinueReadingWidget.refresh(applicationContext)
        return if (failed > 0 && runAttemptCount < 5) Result.retry() else Result.success()
    }

    companion object {
        private const val TAG = "LibraryRestore"
        private const val WORK_NAME = "library-restore"

        /** Called at launch: queues the work only when a book or cover is missing. */
        suspend fun scheduleIfNeeded(context: Context) {
            val books = (context.applicationContext as FolioApp).container.books
            if (books.needingRepair().isEmpty()) return
            val request = OneTimeWorkRequestBuilder<LibraryRestoreWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresStorageNotLow(true)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
