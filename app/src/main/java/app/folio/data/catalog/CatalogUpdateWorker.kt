package app.folio.data.catalog

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.folio.BuildConfig
import app.folio.FolioApp
import app.folio.data.Http
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * Weekly: fetch the catalog snapshot that the GitHub Action publishes as a release asset,
 * check it, and swap it in. This is a static file download, not a backend.
 */
class CatalogUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val url = BuildConfig.CATALOG_URL
        if (url.contains("/OWNER/")) {
            Log.i(TAG, "CATALOG_URL is not configured yet; keeping the bundled catalog")
            return Result.success()
        }
        val store = (applicationContext as FolioApp).container.catalog
        val dir = File(applicationContext.cacheDir, "catalog-update").apply { mkdirs() }
        val gz = File(dir, "catalog.sqlite.gz")
        val db = File(dir, "catalog.sqlite")
        return try {
            Http.download(url, gz)
            GZIPInputStream(gz.inputStream()).use { input -> db.outputStream().use { input.copyTo(it) } }
            gz.delete()
            val version = verify(db)
            if (version == store.meta("version")) {
                db.delete()
                Result.success()
            } else {
                store.replaceWith(db)
                Log.i(TAG, "Catalog updated to $version")
                Result.success()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Catalog update failed", e)
            gz.delete()
            db.delete()
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    /** Open the candidate read-only and make sure it is complete before it replaces the current one. */
    private fun verify(file: File): String {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("PRAGMA quick_check", null).use { c ->
                check(c.moveToFirst() && c.getString(0) == "ok") { "Catalog failed integrity check" }
            }
            val schema = db.rawQuery("SELECT value FROM meta WHERE key = 'schema'", null).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            check(schema == SCHEMA_VERSION) { "Unsupported catalog schema $schema" }
            val count = db.rawQuery("SELECT COUNT(*) FROM book", null).use { c -> c.moveToFirst(); c.getInt(0) }
            check(count > 1000) { "Catalog looks truncated ($count books)" }
            return db.rawQuery("SELECT value FROM meta WHERE key = 'version'", null).use { c ->
                c.moveToFirst(); c.getString(0)
            }
        }
    }

    companion object {
        private const val TAG = "CatalogUpdate"
        private const val WORK_NAME = "catalog-weekly"
        /** Must match SCHEMA in tools/catalog/build_catalog.py. */
        const val SCHEMA_VERSION = "2"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CatalogUpdateWorker>(7, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
