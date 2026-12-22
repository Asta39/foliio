package app.folio.data

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.folio.MainActivity
import app.folio.data.user.UserDatabase
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Back Up Library / Restore From Backup in Settings: one .folio file (a zip) with the library
 * database, the reader's settings and goals, and the books and covers themselves. Downloaded
 * audiobooks are left out: they're large and download again.
 */
class Backup(private val app: Application, private val db: UserDatabase) {

    data class Summary(val books: Int, val bytes: Long)

    suspend fun export(to: Uri): Result<Summary> = withContext(Dispatchers.IO) {
        runCatching {
            // Fold the write-ahead log into the main file so one file holds everything.
            db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
            val dbFile = app.getDatabasePath(DB_NAME)
            var books = 0
            var bytes = 0L
            app.contentResolver.openOutputStream(to, "wt")!!.use { out ->
                ZipOutputStream(out.buffered()).use { zip ->
                    fun put(name: String, file: File) {
                        zip.putNextEntry(ZipEntry(name))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        bytes += file.length()
                    }
                    zip.putNextEntry(ZipEntry(MANIFEST))
                    zip.write(
                        JSONObject()
                            .put("app", "folio")
                            .put("format", FORMAT)
                            .put("dbVersion", DB_VERSION)
                            .put("createdAt", System.currentTimeMillis())
                            .toString().toByteArray(),
                    )
                    zip.closeEntry()
                    put("databases/$DB_NAME", dbFile)
                    PREFS.forEach { name -> prefsFile(name).takeIf { it.exists() }?.let { put("shared_prefs/$name.xml", it) } }
                    FOLDERS.forEach { folder ->
                        File(app.filesDir, folder).walkTopDown().filter { it.isFile }.forEach { f ->
                            put("files/" + f.relativeTo(app.filesDir).invariantSeparatorsPath, f)
                            if (folder == "books") books++
                        }
                    }
                }
            }
            Summary(books, bytes)
        }
    }

    /**
     * Replaces this phone's library with the backup's, then restarts Folio so every screen reads
     * the restored files. Nothing is changed unless the whole backup reads correctly first.
     */
    suspend fun restore(from: Uri, context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val staging = File(app.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
            var manifest: JSONObject? = null
            app.contentResolver.openInputStream(from)!!.use { input ->
                ZipInputStream(input.buffered()).use { zip ->
                    generateSequence { zip.nextEntry }.forEach { entry ->
                        val target = safeTarget(staging, entry.name) ?: error("This backup has a file in an unexpected place.")
                        if (entry.isDirectory) { target.mkdirs(); return@forEach }
                        if (entry.name == MANIFEST) {
                            manifest = JSONObject(zip.readBytes().decodeToString())
                        } else {
                            target.parentFile?.mkdirs()
                            target.outputStream().use { zip.copyTo(it) }
                        }
                    }
                }
            }
            val m = manifest ?: error("This isn't a Folio backup.")
            check(m.optString("app") == "folio") { "This isn't a Folio backup." }
            check(m.optInt("dbVersion") <= DB_VERSION) { "This backup is from a newer Folio. Update Folio, then restore it." }
            val stagedDb = File(staging, "databases/$DB_NAME")
            check(stagedDb.exists()) { "This backup has no library in it." }

            // From here on the backup replaces what's on the phone.
            db.close()
            val dbFile = app.getDatabasePath(DB_NAME)
            listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).forEach { it.delete() }
            stagedDb.copyTo(dbFile, overwrite = true)
            FOLDERS.forEach { folder ->
                File(app.filesDir, folder).deleteRecursively()
                File(staging, "files/$folder").takeIf { it.exists() }?.copyRecursively(File(app.filesDir, folder), overwrite = true)
            }
            PREFS.forEach { name ->
                val staged = File(staging, "shared_prefs/$name.xml")
                if (staged.exists()) staged.copyTo(prefsFile(name), overwrite = true)
            }
            staging.deleteRecursively()
            restart(context)
        }
    }

    private fun prefsFile(name: String) = File(app.applicationInfo.dataDir, "shared_prefs/$name.xml")

    /** Starts Folio afresh: the old process still holds the closed database and old settings. */
    private fun restart(context: Context) {
        val launch = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(launch)
        Runtime.getRuntime().exit(0)
    }

    companion object {
        const val FORMAT = 1
        const val DB_VERSION = 4
        const val DB_NAME = "user.db"
        const val MANIFEST = "folio-backup.json"
        /** Settings and history worth keeping. "audio" (playback positions) is kept too. */
        val PREFS = listOf("reader", "goals", "goal_days", "app", "recommend", "audio")
        val FOLDERS = listOf("books", "covers", "banner")

        /** The file an entry unpacks to, or null if its name would land outside [root] ("../"). */
        fun safeTarget(root: File, name: String): File? {
            val target = File(root, name).canonicalFile
            return target.takeIf { it.path.startsWith(root.canonicalPath + File.separator) }
        }
    }
}
