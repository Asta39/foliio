package app.folio.data.user

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** A book the reader owns a file for: imported from the device or downloaded from a catalog. */
@Entity(tableName = "library_book", indices = [Index("catalogId", unique = true), Index("sourceUrl")])
data class LibraryBook(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val author: String,
    /** Absolute path of the EPUB inside app storage. */
    val filePath: String,
    /** Absolute path of the extracted cover image, if the book has one. */
    val coverPath: String?,
    /**
     * "import" for files the reader added, otherwise the library the file came from: "gutenberg",
     * or a [app.folio.data.sources.BookSource] id such as "wikisource".
     */
    val source: String,
    /** Project Gutenberg number when the book came from the catalog. */
    val catalogId: Int?,
    val addedAt: Long,
    val lastOpenedAt: Long? = null,
    /** Readium Locator as JSON: where to reopen the book. */
    val locatorJson: String? = null,
    /** 0..1 through the whole book. */
    val progression: Double = 0.0,
    val finishedAt: Long? = null,
    /** Where a book from another free library was downloaded from, so it can be fetched again. */
    val sourceUrl: String? = null,
) {
    /** PDFs are stored as .pdf and read page by page; everything else is an EPUB. */
    val isPdf: Boolean get() = filePath.endsWith(".pdf", ignoreCase = true)
}

/**
 * Everything the recommender learns from. Stored raw and weighted at read time, so the
 * weighting can change in an update without losing history. Nothing leaves the device.
 */
@Entity(tableName = "reading_event", indices = [Index("catalogId"), Index("at")])
data class ReadingEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val catalogId: Int?,
    val libraryBookId: Long?,
    val type: String,
    val value: Double = 1.0,
    val at: Long,
)

object EventType {
    const val OPENED = "opened"
    const val READ_MINUTES = "read_minutes"
    /** Audiobook listening time, for reading goals. */
    const val LISTEN_MINUTES = "listen_minutes"
    const val FINISHED = "finished"
    const val WANT_TO_READ = "want_to_read"
    const val MORE_LIKE_THIS = "more_like_this"
    const val NOT_INTERESTED = "not_interested"
}

/** A saved place in a book. EPUBs store a Readium Locator; PDFs store {"page": n}. */
@Entity(tableName = "bookmark", indices = [Index("bookId")])
data class Bookmark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val locatorJson: String,
    /** 0..1 through the whole book, for ordering. */
    val progression: Double,
    /** The chapter title, or "Page n" for a PDF. */
    val label: String,
    val createdAt: Long,
)

/** A highlighted passage in an EPUB, with an optional note. */
@Entity(tableName = "highlight", indices = [Index("bookId")])
data class Highlight(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    /** Readium Locator with the passage as a text quote, so it can be found again after reflow. */
    val locatorJson: String,
    val text: String,
    val note: String?,
    /** ARGB. */
    val color: Int,
    val progression: Double,
    val chapter: String?,
    val createdAt: Long,
)

/**
 * A word the reader looked up while reading, kept for the Word List. Review spaces words out by
 * [box]: each right answer moves a word up a box and pushes its next review further away.
 */
@Entity(tableName = "saved_word", indices = [Index(value = ["word"], unique = true)])
data class SavedWord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Lower case, as looked up. */
    val word: String,
    /** The first definition found, so review works offline. */
    val definition: String,
    val partOfSpeech: String?,
    val bookId: Long?,
    val bookTitle: String?,
    val createdAt: Long,
    /** 0 (new) to [MAX_BOX] (known). */
    val box: Int = 0,
    val dueAt: Long = createdAt,
) {
    companion object {
        const val MAX_BOX = 5
        /** Days until the next review after reaching each box. */
        val BOX_DAYS = listOf(0, 1, 3, 7, 16, 35)
    }
}

@Dao
interface WordDao {
    @Query("SELECT * FROM saved_word ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SavedWord>>

    @Query("SELECT * FROM saved_word WHERE dueAt <= :now AND box < ${SavedWord.MAX_BOX} ORDER BY dueAt LIMIT :limit")
    suspend fun due(now: Long, limit: Int = 20): List<SavedWord>

    @Query("SELECT * FROM saved_word")
    suspend fun all(): List<SavedWord>

    /** A word looked up again keeps its place in review. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(word: SavedWord): Long

    @Query("UPDATE saved_word SET box = :box, dueAt = :dueAt WHERE id = :id")
    suspend fun schedule(id: Long, box: Int, dueAt: Long)

    @Query("DELETE FROM saved_word WHERE id = :id")
    suspend fun delete(id: Long)
}

/** A shelf the reader makes in their library, like "Fantasy" or "Reading with Amani". */
@Entity(tableName = "book_collection")
data class BookCollection(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
)

@Entity(tableName = "collection_entry", primaryKeys = ["collectionId", "bookId"], indices = [Index("bookId")])
data class CollectionEntry(
    val collectionId: Long,
    val bookId: Long,
    val addedAt: Long,
)

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM bookmark WHERE bookId = :bookId ORDER BY progression")
    fun bookmarks(bookId: Long): Flow<List<Bookmark>>

    @Insert
    suspend fun insert(bookmark: Bookmark): Long

    @Query("DELETE FROM bookmark WHERE id = :id")
    suspend fun deleteBookmark(id: Long)

    @Query("SELECT * FROM highlight WHERE bookId = :bookId ORDER BY progression")
    fun highlights(bookId: Long): Flow<List<Highlight>>

    @Insert
    suspend fun insert(highlight: Highlight): Long

    /** Every highlight in every book, newest first, for Highlights & Notes. */
    @Query("SELECT * FROM highlight ORDER BY createdAt DESC")
    fun observeAllHighlights(): Flow<List<Highlight>>

    @Query("SELECT * FROM highlight")
    suspend fun allHighlights(): List<Highlight>

    @Query("SELECT * FROM bookmark")
    suspend fun allBookmarks(): List<Bookmark>

    @Query("UPDATE highlight SET note = :note WHERE id = :id")
    suspend fun setNote(id: Long, note: String?)

    @Query("UPDATE highlight SET color = :color WHERE id = :id")
    suspend fun setColor(id: Long, color: Int)

    @Query("DELETE FROM highlight WHERE id = :id")
    suspend fun deleteHighlight(id: Long)

    @Query("DELETE FROM bookmark WHERE bookId = :bookId")
    suspend fun deleteBookmarksOf(bookId: Long)

    @Query("DELETE FROM highlight WHERE bookId = :bookId")
    suspend fun deleteHighlightsOf(bookId: Long)
}

@Dao
interface CollectionDao {
    @Query("SELECT * FROM book_collection ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<BookCollection>>

    @Query("SELECT * FROM collection_entry")
    fun observeEntries(): Flow<List<CollectionEntry>>

    @Insert
    suspend fun insert(collection: BookCollection): Long

    @Query("UPDATE book_collection SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM book_collection WHERE id = :id")
    suspend fun deleteCollection(id: Long)

    @Query("DELETE FROM collection_entry WHERE collectionId = :collectionId")
    suspend fun clear(collectionId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(entry: CollectionEntry)

    @Query("DELETE FROM collection_entry WHERE collectionId = :collectionId AND bookId = :bookId")
    suspend fun remove(collectionId: Long, bookId: Long)

    @Query("DELETE FROM collection_entry WHERE bookId = :bookId")
    suspend fun removeBook(bookId: Long)
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library_book ORDER BY COALESCE(lastOpenedAt, addedAt) DESC")
    fun observeRecent(): Flow<List<LibraryBook>>

    @Query(
        "SELECT * FROM library_book WHERE finishedAt IS NULL AND lastOpenedAt IS NOT NULL " +
            "ORDER BY lastOpenedAt DESC LIMIT :limit",
    )
    fun observeContinue(limit: Int = 10): Flow<List<LibraryBook>>

    /** The book the home-screen widget offers: the latest one opened and not yet finished. */
    @Query("SELECT * FROM library_book WHERE finishedAt IS NULL AND lastOpenedAt IS NOT NULL ORDER BY lastOpenedAt DESC LIMIT 1")
    suspend fun continueReading(): LibraryBook?

    @Query("SELECT * FROM library_book WHERE id = :id")
    suspend fun get(id: Long): LibraryBook?

    @Query("SELECT * FROM library_book WHERE catalogId = :catalogId")
    suspend fun byCatalogId(catalogId: Int): LibraryBook?

    @Query("SELECT * FROM library_book WHERE catalogId = :catalogId")
    fun observeByCatalogId(catalogId: Int): Flow<LibraryBook?>

    @Query("SELECT * FROM library_book WHERE sourceUrl = :url LIMIT 1")
    suspend fun bySourceUrl(url: String): LibraryBook?

    @Query("SELECT * FROM library_book WHERE sourceUrl = :url LIMIT 1")
    fun observeBySourceUrl(url: String): Flow<LibraryBook?>

    @Query("SELECT * FROM library_book")
    suspend fun all(): List<LibraryBook>

    @Insert
    suspend fun insert(book: LibraryBook): Long

    @Query("UPDATE library_book SET filePath = :filePath, coverPath = :coverPath WHERE id = :id")
    suspend fun setFiles(id: Long, filePath: String, coverPath: String?)

    @Query("UPDATE library_book SET lastOpenedAt = :at WHERE id = :id")
    suspend fun markOpened(id: Long, at: Long)

    @Query("UPDATE library_book SET locatorJson = :locatorJson, progression = :progression WHERE id = :id")
    suspend fun savePosition(id: Long, locatorJson: String, progression: Double)

    @Query("UPDATE library_book SET finishedAt = :at WHERE id = :id AND finishedAt IS NULL")
    suspend fun markFinished(id: Long, at: Long): Int

    @Query("DELETE FROM library_book WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface EventDao {
    @Insert
    suspend fun insert(event: ReadingEvent)

    @Query("SELECT * FROM reading_event WHERE at >= :since ORDER BY at")
    suspend fun since(since: Long): List<ReadingEvent>

    @Query("SELECT * FROM reading_event ORDER BY at")
    fun observeAll(): Flow<List<ReadingEvent>>

    @Query("SELECT DISTINCT catalogId FROM reading_event WHERE type = :type AND catalogId IS NOT NULL")
    fun observeCatalogIdsWith(type: String): Flow<List<Int>>

    @Query("DELETE FROM reading_event WHERE type = :type AND catalogId = :catalogId")
    suspend fun deleteFor(type: String, catalogId: Int)

    @Query("SELECT * FROM reading_event ORDER BY at")
    suspend fun all(): List<ReadingEvent>

    /** "Reset recommendations": forget the signals but keep the library and reading positions. */
    @Query("DELETE FROM reading_event")
    suspend fun clear()
}

@Database(
    entities = [LibraryBook::class, ReadingEvent::class, Bookmark::class, Highlight::class, BookCollection::class, CollectionEntry::class, SavedWord::class],
    version = 4,
    exportSchema = false,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun events(): EventDao
    abstract fun annotations(): AnnotationDao
    abstract fun collections(): CollectionDao
    abstract fun words(): WordDao

    companion object {
        fun create(context: Context): UserDatabase =
            Room.databaseBuilder(context, UserDatabase::class.java, "user.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()

        /** Version 4 adds the Word List. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `saved_word` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `word` TEXT NOT NULL, `definition` TEXT NOT NULL, `partOfSpeech` TEXT, `bookId` INTEGER, `bookTitle` TEXT, `createdAt` INTEGER NOT NULL, `box` INTEGER NOT NULL, `dueAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_saved_word_word` ON `saved_word` (`word`)")
            }
        }

        /** Version 3 records where books from the other free libraries came from. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `library_book` ADD COLUMN `sourceUrl` TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_book_sourceUrl` ON `library_book` (`sourceUrl`)")
            }
        }

        /** Version 2 adds bookmarks, highlights and collections. Existing books and progress are kept. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `bookmark` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `bookId` INTEGER NOT NULL, `locatorJson` TEXT NOT NULL, `progression` REAL NOT NULL, `label` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bookmark_bookId` ON `bookmark` (`bookId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `highlight` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `bookId` INTEGER NOT NULL, `locatorJson` TEXT NOT NULL, `text` TEXT NOT NULL, `note` TEXT, `color` INTEGER NOT NULL, `progression` REAL NOT NULL, `chapter` TEXT, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_highlight_bookId` ON `highlight` (`bookId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `book_collection` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `collection_entry` (`collectionId` INTEGER NOT NULL, `bookId` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`collectionId`, `bookId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collection_entry_bookId` ON `collection_entry` (`bookId`)")
            }
        }
    }
}
