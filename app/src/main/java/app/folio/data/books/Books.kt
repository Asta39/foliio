package app.folio.data.books

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import app.folio.data.Http
import app.folio.data.catalog.gutenbergEpubUrl
import app.folio.data.catalog.CatalogBook
import app.folio.data.sources.OnlineBook
import app.folio.data.sources.SourceFeeds
import app.folio.data.user.EventType
import app.folio.data.user.LibraryBook
import app.folio.data.user.ReadingEvent
import app.folio.data.user.UserDatabase
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.cover
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.resource.TransformingContainer
import org.readium.r2.shared.util.resource.map
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

private val HTML_EXTENSIONS = setOf("xhtml", "html", "htm")

/**
 * Readium 3.4's page scripts use `currentCSSZoom`, which Chromium only has from version 128. On an
 * older Android System WebView every highlight, note and look-up failed because the selection's
 * box came back as NaN. Where the property is missing this reports 1.
 *
 * Not the real zoom, on purpose. Readium sizes text by zooming `<body>` and divides both the text's
 * boxes and the scroll offset by this value, which is right for Chromium 128+, where boxes come back
 * zoomed. Older Chromium already reports them unzoomed, so no single value fixes both: 1 keeps
 * selections, and highlights on a chapter's first page, exact; with text size other than 100%,
 * highlights on its later pages sit a little to the side. (The real zoom shifted every page.)
 */
internal fun injectZoomPolyfill(html: String): String {
    val head = Regex("<head(\\s[^>]*)?>", RegexOption.IGNORE_CASE).find(html) ?: return html
    val script = "<script type=\"text/javascript\">if(!('currentCSSZoom' in Element.prototype)){" +
        // No "&" or "<" here: chapters are XHTML, where either would be an XML error.
        "Object.defineProperty(Element.prototype,'currentCSSZoom',{get:function(){return 1},configurable:true});}</script>"
    return html.substring(0, head.range.last + 1) + script + html.substring(head.range.last + 1)
}

/** Readium's parsing stack, created once. */
class ReadiumServices(application: Application) {
    val httpClient = DefaultHttpClient(userAgent = Http.userAgent)
    val assetRetriever = AssetRetriever(application.contentResolver, httpClient)
    private val parser = DefaultPublicationParser(application, httpClient, assetRetriever, null)
    private val opener = PublicationOpener(parser)

    /** Wraps a book's HTML files so each one gets [injectZoomPolyfill]; everything else passes through. */
    private val patchHtml: Publication.Builder.() -> Unit = {
        container = TransformingContainer(container) { url, resource ->
            if (url.path.orEmpty().substringAfterLast('.').lowercase() in HTML_EXTENSIONS) {
                resource.map { bytes -> Try.success(injectZoomPolyfill(bytes.decodeToString()).encodeToByteArray()) }
            } else {
                resource
            }
        }
    }

    suspend fun open(file: File): Result<Publication> {
        val asset = assetRetriever.retrieve(file).getOrElse {
            return Result.failure(IllegalStateException(it.message))
        }
        // Passed here, not to PublicationOpener's constructor: Readium 3.4 only applies open()'s hook.
        val publication = opener.open(asset, allowUserInteraction = false, onCreatePublication = patchHtml).getOrElse {
            asset.close()
            return Result.failure(IllegalStateException(it.message))
        }
        return Result.success(publication)
    }
}

/** Adds books to the library: from the phone (Storage Access Framework) or from the catalog. */
class BookRepository(
    private val application: Application,
    private val db: UserDatabase,
    private val readium: ReadiumServices,
) {
    private val booksDir = File(application.filesDir, "books").apply { mkdirs() }
    private val coversDir = File(application.filesDir, "covers").apply { mkdirs() }

    /** The result of an import: the book, and whether it was in the library already. */
    data class Imported(val book: LibraryBook, val alreadyInLibrary: Boolean)

    /**
     * Copy an EPUB or PDF the reader picked into app storage and add it to the library.
     * The format comes from the file's first bytes, not its name or the sending app's label.
     * A file that's already in the library (the same bytes) isn't added again: the copy there,
     * with its place, highlights and bookmarks, is returned instead.
     */
    suspend fun import(uri: Uri): Result<Imported> {
        val name = UUID.randomUUID().toString()
        val copy = File(booksDir, "$name.part")
        // The copy becomes the book's file, or is a duplicate, or the import failed or was
        // stopped part-way: in every case nothing should be left behind under its temporary name.
        return try {
            importCopy(uri, name, copy)
        } finally {
            copy.delete()
        }
    }

    private suspend fun importCopy(uri: Uri, name: String, copy: File): Result<Imported> = runCatching {
        val displayName = withContext(Dispatchers.IO) {
            application.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Could not open the file" }
                copy.outputStream().use { input.copyTo(it) }
            }
            runCatching {
                application.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()
        }
        sameBookAs(copy)?.let { existing ->
            copy.delete()
            return@runCatching Imported(existing, alreadyInLibrary = true)
        }
        val title = displayName?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.ifBlank { null }
        val book = if (isPdf(copy)) {
            val file = File(booksDir, "$name.pdf").also { copy.renameTo(it) }
            addPdf(file, name, title ?: "Untitled PDF")
        } else {
            val file = File(booksDir, "$name.epub").also { copy.renameTo(it) }
            addFile(file, name, source = "import", catalogId = null, fallbackTitle = title, fallbackAuthor = "")
        }
        Imported(book, alreadyInLibrary = false)
    }.onFailure { /* the caller shows the message */ }

    /** The library book whose file has exactly these bytes, if any. Sizes are compared first, so this is quick. */
    private suspend fun sameBookAs(file: File): LibraryBook? = withContext(Dispatchers.IO) {
        val size = file.length()
        db.library().all().firstOrNull { book ->
            val other = File(book.filePath)
            other.isFile && other.length() == size && sameBytes(file, other)
        }
    }

    /** An EPUB is a ZIP archive, which starts with "PK". */
    private suspend fun isZip(file: File): Boolean = withContext(Dispatchers.IO) {
        val head = ByteArray(2)
        file.inputStream().use { it.read(head) } == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
    }

    private suspend fun isPdf(file: File): Boolean = withContext(Dispatchers.IO) {
        // A PDF starts with "%PDF-", allowed anywhere in the first 1 KB.
        val head = ByteArray(1024)
        val read = file.inputStream().use { it.read(head) }.coerceAtLeast(0)
        String(head, 0, read, Charsets.ISO_8859_1).contains("%PDF-")
    }

    /** PDFs keep the file's name as their title; the first page becomes the cover. */
    private suspend fun addPdf(
        file: File,
        name: String,
        title: String,
        author: String = "",
        source: String = "import",
        sourceUrl: String? = null,
    ): LibraryBook {
        val document = withContext(Dispatchers.IO) {
            runCatching { PdfDocument.open(file) }.getOrElse {
                file.delete()
                throw IllegalArgumentException(
                    if (it is SecurityException) "This PDF is password-protected, so Folio can't open it."
                    else "This file isn't a readable PDF.",
                )
            }
        }
        try {
            if (document.pageCount == 0) {
                file.delete()
                throw IllegalArgumentException("This PDF has no pages.")
            }
            val coverPath = document.render(0, COVER_WIDTH_PX)?.let { bitmap ->
                withContext(Dispatchers.IO) {
                    val out = File(coversDir, "$name.jpg")
                    out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    bitmap.recycle()
                    out.path
                }
            }
            val book = LibraryBook(
                title = title,
                author = author,
                filePath = file.path,
                coverPath = coverPath,
                source = source,
                catalogId = null,
                addedAt = System.currentTimeMillis(),
                sourceUrl = sourceUrl,
            )
            return book.copy(id = db.library().insert(book))
        } finally {
            document.close()
        }
    }

    /** Download a catalog book (user-initiated) and add it. Returns the existing copy if already owned. */
    suspend fun download(book: CatalogBook, onProgress: (Float) -> Unit): Result<LibraryBook> = runCatching {
        db.library().byCatalogId(book.id)?.let { return@runCatching it }
        val name = "pg${book.id}"
        val file = File(booksDir, "$name.epub")
        Http.download(book.epubUrl, file, onProgress)
        addFile(file, name, source = "gutenberg", catalogId = book.id, fallbackTitle = book.title, fallbackAuthor = book.author)
    }

    /**
     * Download a book from one of the other free libraries (user-initiated) and add it. The format
     * is read from the file itself: some libraries label PDFs and EPUBs loosely.
     */
    suspend fun download(book: OnlineBook, onProgress: (Float) -> Unit): Result<LibraryBook> = runCatching {
        val url = requireNotNull(book.fileUrl) { "This book has no file to download." }
        db.library().bySourceUrl(url)?.let { return@runCatching it }
        val name = book.source.id + "-" + sha1(url).take(16)
        val part = File(booksDir, "$name.download")
        try {
            Http.download(url, part, onProgress)
            // Some libraries answer with a "your download has started" page that forwards to the
            // file, as a browser would follow. Follow it once, on the same site only.
            if (!isZip(part) && !isPdf(part)) {
                val page = withContext(Dispatchers.IO) { part.takeIf { it.length() < 2_000_000 }?.readText() }.orEmpty()
                val next = SourceFeeds.forwardedDownload(page, url)
                    ?: throw IllegalArgumentException("${book.source.label} sent a web page instead of the book. Try again later, or open it on ${book.source.label}.")
                Http.download(next, part, onProgress)
                require(isZip(part) || isPdf(part)) { "${book.source.label} sent a web page instead of the book. Try again later, or open it on ${book.source.label}." }
            }
            if (isPdf(part)) {
                val file = File(booksDir, "$name.pdf").also { part.renameTo(it) }
                addPdf(file, name, book.title, book.author, source = book.source.id, sourceUrl = url)
            } else {
                val file = File(booksDir, "$name.epub").also { part.renameTo(it) }
                addFile(file, name, source = book.source.id, catalogId = null, fallbackTitle = book.title, fallbackAuthor = book.author, sourceUrl = url)
            }
        } finally {
            part.delete()
        }
    }

    private suspend fun addFile(
        file: File,
        name: String,
        source: String,
        catalogId: Int?,
        fallbackTitle: String?,
        fallbackAuthor: String,
        sourceUrl: String? = null,
    ): LibraryBook {
        val publication = readium.open(file).getOrElse {
            file.delete()
            throw IllegalArgumentException("This file isn't a readable EPUB (${it.message})")
        }
        val coverPath = publication.cover()?.let { bitmap ->
            withContext(Dispatchers.IO) {
                val out = File(coversDir, "$name.jpg")
                out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                out.path
            }
        }
        val book = LibraryBook(
            title = publication.metadata.title ?: fallbackTitle ?: "Untitled",
            author = publication.metadata.authors.joinToString(", ") { it.name }.ifBlank { fallbackAuthor },
            filePath = file.path,
            coverPath = coverPath,
            source = source,
            catalogId = catalogId,
            addedAt = System.currentTimeMillis(),
            sourceUrl = sourceUrl,
        )
        publication.close() // metadata is all we need here; the reader opens its own copy
        val id = db.library().insert(book)
        return book.copy(id = id)
    }

    private companion object {
        const val COVER_WIDTH_PX = 600
    }

    /** Where [book]'s file is on this phone, if it is: its saved path, or its name in the books folder. */
    private fun fileOf(book: LibraryBook): File? =
        File(book.filePath).takeIf { it.isFile } ?: File(booksDir, File(book.filePath).name).takeIf { it.isFile }

    /**
     * [book] with its file and cover in place, fetching them again if they're missing, as after a
     * restore on a new phone: books and covers are left out of Android's cloud backup, which allows
     * only 25 MB. A book from Project Gutenberg or another free library downloads again; a file the
     * reader imported can't, so that fails with a message saying so.
     */
    suspend fun ensureFile(book: LibraryBook): Result<LibraryBook> = runCatching {
        val file = fileOf(book) ?: run {
            val catalogId = book.catalogId
            val url = when {
                book.source == "gutenberg" && catalogId != null -> gutenbergEpubUrl(catalogId)
                else -> book.sourceUrl
            }
            requireNotNull(url) {
                "This book's file isn't on this phone. Files you import aren't part of Android's cloud backup, so import it again from where you keep it."
            }
            val target = File(booksDir, File(book.filePath).name)
            try {
                Http.download(url, target)
            } catch (e: java.io.IOException) {
                target.delete()
                throw java.io.IOException("Couldn't download this book again. Check your connection and try again.", e)
            }
            target
        }
        val cover = book.coverPath?.takeIf { File(it).isFile } ?: rebuildCover(file)
        if (file.path == book.filePath && cover == book.coverPath) {
            book
        } else {
            book.copy(filePath = file.path, coverPath = cover).also { db.library().setFiles(it.id, it.filePath, it.coverPath) }
        }
    }

    /** Books with something [ensureFile] can put back: a downloaded book's file, or any cover. */
    suspend fun needingRepair(): List<LibraryBook> = withContext(Dispatchers.IO) {
        db.library().all().filter { book ->
            needsRepair(book, fileHere = fileOf(book) != null, coverHere = book.coverPath?.let { File(it).isFile } == true)
        }
    }

    /** A cover made again from the book itself. */
    private suspend fun rebuildCover(file: File): String? = runCatching {
        val name = file.nameWithoutExtension
        val bitmap = if (file.extension.equals("pdf", ignoreCase = true)) {
            val document = withContext(Dispatchers.IO) { PdfDocument.open(file) }
            try { document.render(0, COVER_WIDTH_PX) } finally { document.close() }
        } else {
            val publication = readium.open(file).getOrElse { return@runCatching null }
            try { publication.cover() } finally { publication.close() }
        } ?: return@runCatching null
        withContext(Dispatchers.IO) {
            File(coversDir, "$name.jpg").also { out -> out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }.path
        }
    }.getOrNull()

    suspend fun remove(book: LibraryBook) = withContext(Dispatchers.IO) {
        db.library().delete(book.id)
        db.annotations().deleteBookmarksOf(book.id)
        db.annotations().deleteHighlightsOf(book.id)
        db.collections().removeBook(book.id)
        app.folio.reader.ReaderViewModel.forgetBookAppearance(application.getSharedPreferences("reader", Application.MODE_PRIVATE), book.id)
        File(book.filePath).delete()
        book.coverPath?.let { File(it).delete() }
    }

    /** @return true the first time: a book already finished isn't finished again. */
    suspend fun markFinished(book: LibraryBook): Boolean {
        val now = System.currentTimeMillis()
        if (db.library().markFinished(book.id, now) == 0) return false
        db.events().insert(ReadingEvent(catalogId = book.catalogId, libraryBookId = book.id, type = EventType.FINISHED, at = now))
        return true
    }

    suspend fun record(type: String, catalogId: Int?, libraryBookId: Long? = null, value: Double = 1.0) {
        db.events().insert(
            ReadingEvent(catalogId = catalogId, libraryBookId = libraryBookId, type = type, value = value, at = System.currentTimeMillis()),
        )
    }
}

/** Whether two files hold exactly the same bytes. */
internal fun sameBytes(a: File, b: File): Boolean {
    if (a.length() != b.length()) return false
    a.inputStream().buffered().use { x ->
        b.inputStream().buffered().use { y ->
            val bufA = ByteArray(64 * 1024)
            val bufB = ByteArray(64 * 1024)
            while (true) {
                val n = x.readFully(bufA)
                val m = y.readFully(bufB)
                if (n != m) return false
                if (n == 0) return true
                for (i in 0 until n) if (bufA[i] != bufB[i]) return false
            }
        }
    }
}

/** Fills [buffer] as far as the stream allows; the count read, 0 at the end. */
private fun java.io.InputStream.readFully(buffer: ByteArray): Int {
    var total = 0
    while (total < buffer.size) {
        val read = read(buffer, total, buffer.size - total)
        if (read < 0) break
        total += read
    }
    return total
}

/**
 * Whether there's something to put back for [book]: a downloaded book whose file is missing (it
 * can be downloaded again), or a book whose file is here but whose cover isn't.
 */
internal fun needsRepair(book: LibraryBook, fileHere: Boolean, coverHere: Boolean): Boolean =
    if (fileHere) !coverHere else (book.source == "gutenberg" && book.catalogId != null) || book.sourceUrl != null

private fun sha1(text: String): String =
    java.security.MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
