package app.folio.data.catalog

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The offline catalog: a read-only SQLite file built by tools/catalog/build_catalog.py.
 *
 * First launch copies the starter snapshot bundled in assets. CatalogUpdateWorker later swaps
 * in the weekly snapshot with [replaceWith]. Nothing here talks to a server.
 */
class CatalogStore(private val context: Context) {

    private val dir = File(context.filesDir, "catalog").apply { mkdirs() }
    private val current = File(dir, "catalog.sqlite")
    private val mutex = Mutex()
    private var db: SQLiteDatabase? = null

    private val _version = MutableStateFlow<String?>(null)
    /** Changes whenever a new snapshot goes live, so screens can reload. */
    val version: StateFlow<String?> = _version.asStateFlow()

    private suspend fun database(): SQLiteDatabase = mutex.withLock {
        db?.let { return it }
        withContext(Dispatchers.IO) {
            if (!current.exists()) copyStarter() else refreshStarterAfterUpdate()
            SQLiteDatabase.openDatabase(current.path, null, SQLiteDatabase.OPEN_READONLY).also {
                db = it
                _version.value = readMeta(it, "version")
            }
        }
    }

    private fun copyStarter() {
        val tmp = File(dir, "starter.tmp")
        context.assets.open(STARTER_ASSET).use { input -> tmp.outputStream().use { input.copyTo(it) } }
        check(tmp.renameTo(current)) { "Could not move the built-in catalog into place" }
        markStarterChecked()
    }

    /**
     * An app update can ship a newer built-in catalog than the copy on the phone (for example
     * when the weekly update has never run). Once per installed version, compare the two and
     * keep the newer one. Versions are build timestamps (yyyyMMddHHmm), so they sort as text.
     */
    private fun refreshStarterAfterUpdate() {
        if (starterMarker.takeIf { it.exists() }?.readText() == installedVersion()) return
        val tmp = File(dir, "starter.tmp")
        context.assets.open(STARTER_ASSET).use { input -> tmp.outputStream().use { input.copyTo(it) } }
        val bundled = versionOf(tmp)
        val onPhone = versionOf(current)
        if (bundled != null && (onPhone == null || bundled > onPhone)) {
            check(tmp.renameTo(current)) { "Could not move the built-in catalog into place" }
        } else {
            tmp.delete()
        }
        markStarterChecked()
    }

    private val starterMarker get() = File(dir, "starter.checked")

    private fun markStarterChecked() = starterMarker.writeText(installedVersion())

    private fun installedVersion(): String =
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()

    private fun versionOf(file: File): String? = runCatching {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { readMeta(it, "version") }
    }.getOrNull()

    /** Swap in a freshly downloaded and checked snapshot. */
    suspend fun replaceWith(candidate: File) = mutex.withLock {
        withContext(Dispatchers.IO) {
            db?.close()
            db = null
            check(candidate.renameTo(current)) { "Could not move the new catalog into place" }
        }
        // Reopen eagerly so `version` updates for observers.
        database()
    }

    suspend fun meta(key: String): String? = readMeta(database(), key)

    suspend fun book(id: Int): CatalogBook? = query("SELECT $COLUMNS FROM book WHERE id = ?", arrayOf(id.toString())).firstOrNull()

    suspend fun books(ids: Collection<Int>): List<CatalogBook> {
        if (ids.isEmpty()) return emptyList()
        val byId = ids.chunked(500).flatMap { chunk ->
            query("SELECT $COLUMNS FROM book WHERE id IN (${chunk.joinToString(",")})")
        }.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    suspend fun popular(limit: Int, language: String? = null): List<CatalogBook> =
        if (language == null) {
            query("SELECT $COLUMNS FROM book ORDER BY downloads DESC LIMIT $limit")
        } else {
            query("SELECT $COLUMNS FROM book WHERE language = ? ORDER BY downloads DESC LIMIT $limit", arrayOf(language))
        }

    suspend fun trending(limit: Int): List<CatalogBook> =
        query("SELECT $COLUMNS FROM book WHERE trend > 0 ORDER BY trend DESC, downloads DESC LIMIT $limit")
            .ifEmpty { popular(limit) }

    suspend fun byTag(tag: String, limit: Int): List<CatalogBook> = query(
        "SELECT $COLUMNS FROM book WHERE id IN (" +
            "SELECT book_id FROM book_tag WHERE tag_id = (SELECT id FROM tag WHERE name = ?)) " +
            "ORDER BY downloads DESC LIMIT $limit",
        arrayOf(tag),
    )

    /**
     * Books sharing the most tags with [tags]: the recommender's candidate pool.
     * @param languages only books in these languages (all when empty). Without this, translations
     *   of what you read win: they share its author and subjects.
     */
    suspend fun candidatesFor(tags: Collection<String>, limit: Int, languages: Collection<String> = emptyList()): List<CatalogBook> {
        if (tags.isEmpty()) return emptyList()
        val wanted = tags.take(400)
        val tagMarks = wanted.joinToString(",") { "?" }
        val langFilter = if (languages.isEmpty()) "" else
            "AND bt.book_id IN (SELECT id FROM book WHERE language IN (${languages.joinToString(",") { "?" }})) "
        return query(
            "SELECT $COLUMNS FROM book WHERE id IN (" +
                "SELECT bt.book_id FROM book_tag bt WHERE bt.tag_id IN (SELECT id FROM tag WHERE name IN ($tagMarks)) " +
                langFilter +
                "GROUP BY bt.book_id ORDER BY COUNT(*) DESC LIMIT $limit)",
            (wanted + languages).toTypedArray(),
        )
    }

    /** Shelves for "Browse": the most common bookshelf tags. */
    suspend fun topShelves(limit: Int): List<String> = withContext(Dispatchers.IO) {
        database().rawQuery(
            "SELECT name FROM tag WHERE name LIKE 'b:%' ORDER BY book_count DESC LIMIT $limit",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    }

    /** Full-text search over title, author and subjects (FTS4, prefix match on the last word). */
    suspend fun search(text: String, limit: Int = 50): List<CatalogBook> {
        val terms = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            .map { it.replace(Regex("[^\\p{L}\\p{N}]"), "") }.filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        val match = terms.dropLast(1).joinToString(" ") + " " + terms.last() + "*"
        return query(
            "SELECT $COLUMNS FROM book WHERE id IN (SELECT docid FROM book_fts WHERE book_fts MATCH ?) " +
                "ORDER BY downloads DESC LIMIT $limit",
            arrayOf(match.trim()),
        )
    }

    suspend fun audiobookFor(gutenbergId: Int): Audiobook? = withContext(Dispatchers.IO) {
        database().rawQuery(
            "SELECT id, title, authors, gutenberg_id, url_librivox, url_rss, url_zip, total_seconds " +
                "FROM audiobook WHERE gutenberg_id = ? ORDER BY total_seconds DESC LIMIT 1",
            arrayOf(gutenbergId.toString()),
        ).use { c ->
            if (!c.moveToFirst()) {
                null
            } else {
                Audiobook(
                    id = c.getInt(0),
                    title = c.getString(1),
                    author = c.getString(2) ?: "",
                    gutenbergId = if (c.isNull(3)) null else c.getInt(3),
                    librivoxUrl = c.getString(4),
                    rssUrl = c.getString(5),
                    zipUrl = c.getString(6),
                    totalSeconds = c.getInt(7),
                )
            }
        }
    }

    private suspend fun query(sql: String, args: Array<String>? = null): List<CatalogBook> = withContext(Dispatchers.IO) {
        database().rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(c.toBook()) } }
    }

    private fun readMeta(db: SQLiteDatabase, key: String): String? =
        db.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun Cursor.toBook() = CatalogBook(
        id = getInt(0),
        title = getString(1),
        author = displayAuthor(getString(2)),
        language = getString(3) ?: "",
        subjects = getString(4).splitList(),
        shelves = getString(5).splitList(),
        tags = getString(6).splitList(),
        downloads = getInt(7),
        trend = getDouble(8),
        hasAudio = getInt(9) == 1,
    )

    companion object {
        const val STARTER_ASSET = "catalog/starter.sqlite"
        private const val COLUMNS =
            "id, title, authors, language, subjects, shelves, tags, downloads, trend, has_audio"

        private fun String?.splitList(): List<String> =
            this?.split('|')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

        /** "Austen, Jane, 1775-1817|Doe, J." -> "Jane Austen, J. Doe" */
        /**
         * Gutenberg's "Last, First, dates" form, shown first name first:
         * "Wells, H. G. (Herbert George), 1866-1946" -> "H. G. Wells" (the spelled-out name in
         * brackets is dropped), "Augustine, of Hippo, Saint" -> "Augustine of Hippo".
         */
        fun displayAuthor(raw: String?): String = raw.splitList().joinToString(", ") { one ->
            val cleaned = one
                .replace(Regex("\\s*\\(.*?\\)"), "")
                .replace(Regex("\\s*\\[.*?]"), "")
            val parts = cleaned.split(",").map { it.trim() }
                .filter { it.isNotEmpty() && !it.first().isDigit() && !it.startsWith("-") && !it.contains(Regex("\\d")) }
            when {
                parts.size < 2 -> parts.firstOrNull() ?: one.trim()
                // "of Hippo", "da Vinci": a by-name, not a first name.
                parts[1].first().isLowerCase() -> "${parts[0]} ${parts[1]}"
                else -> "${parts[1]} ${parts[0]}"
            }
        }
    }
}
