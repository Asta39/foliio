package app.folio.data.books

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.RectF
import android.graphics.pdf.models.selection.SelectionBoundary
import kotlin.math.abs
import android.graphics.pdf.models.selection.PageSelection
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A PDF opened with Android's built-in renderer: no extra library or licence. The renderer
 * draws one page at a time and is not thread-safe, so every call takes the same lock.
 */
class PdfDocument private constructor(
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) {
    val pageCount: Int = renderer.pageCount
    private val lock = Mutex()
    private var closed = false

    /** Page [index] drawn on white, [widthPx] wide, keeping the page's proportions. */
    suspend fun render(index: Int, widthPx: Int): Bitmap? = lock.withLock {
        if (closed) return@withLock null
        withContext(Dispatchers.IO) {
            renderer.openPage(index).use { page ->
                val width = widthPx.coerceIn(1, MAX_PAGE_PX)
                val height = (width * page.height / page.width.toFloat()).roundToInt().coerceIn(1, MAX_PAGE_PX * 2)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                    bitmap.eraseColor(Color.WHITE) // PDFs assume paper; transparent pages would show the theme through
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    // Upload to the GPU now, off the main thread, so the first frame showing it doesn't stall.
                    bitmap.prepareToDraw()
                }
            }
        }
    }

    private val sizes = HashMap<Int, android.util.Size>()

    /** Page [index]'s size in points (1/72 inch), which is what text boxes are measured in. */
    suspend fun pageSize(index: Int): android.util.Size? = sizes[index] ?: lock.withLock {
        if (closed) return@withLock null
        withContext(Dispatchers.IO) {
            renderer.openPage(index).use { android.util.Size(it.width, it.height) }.also { sizes[index] = it }
        }
    }

    /** Text search needs Android 15; on older phones the reader hides the search button. */
    val canSearch: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

    /** Every match of [query] on page [index], with a line of context and where it sits on the page. */
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    suspend fun searchPage(index: Int, query: String): List<PdfMatch> = lock.withLock {
        if (closed) return@withLock emptyList()
        withContext(Dispatchers.IO) {
            renderer.openPage(index).use { page ->
                val matches = page.searchText(query)
                if (matches.isEmpty()) return@use emptyList()
                val text = page.textContents.joinToString("") { it.text }
                matches.map { m ->
                    val start = m.textStartIndex.coerceIn(0, text.length)
                    val end = (start + query.length).coerceAtMost(text.length)
                    fun tidy(s: String) = s.replace(Regex("""\s+"""), " ")
                    val from = (start - SNIPPET_BEFORE).coerceAtLeast(0)
                    val to = (end + SNIPPET_AFTER).coerceAtMost(text.length)
                    PdfMatch(
                        page = index,
                        before = (if (from > 0) "…" else "") + tidy(text.substring(from, start)).trimStart(),
                        match = text.substring(start, end),
                        after = tidy(text.substring(end, to)).trimEnd() + if (to < text.length) "…" else "",
                        bounds = m.bounds.map { RectF(it) },
                        pageWidth = page.width,
                    )
                }
            }
        }
    }

    /** The text layer of page [index], or "" for a scanned page with none. */
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    suspend fun pageText(index: Int): String = lock.withLock {
        if (closed) return@withLock ""
        withContext(Dispatchers.IO) {
            runCatching { renderer.openPage(index).use { page -> page.textContents.joinToString("") { it.text } } }.getOrDefault("")
        }
    }

    /**
     * The text between two points on page [index] (in page points). The same point twice selects
     * the word under it. Null where there's no text, as on a scanned page.
     */
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    suspend fun select(index: Int, start: Point, stop: Point): PdfSelection? = lock.withLock {
        if (closed) return@withLock null
        withContext(Dispatchers.IO) {
            renderer.openPage(index).use { page ->
                val raw = runCatching { page.selectContent(SelectionBoundary(start), SelectionBoundary(stop)) }.getOrNull()
                    ?: return@use null
                val selection = snapToWords(page, raw)
                val parts = selection.selectedTextContents
                val text = parts.joinToString("") { it.text }.replace(Regex("""\s*[\r\n]+\s*"""), " ").trim()
                val bounds = parts.flatMap { p -> p.bounds.map { RectF(it) } }.filter { it.width() > 0f && it.height() > 0f }
                if (text.isEmpty() || bounds.isEmpty()) null else PdfSelection(index, text, bounds, page.width, page.height)
            }
        }
    }

    /**
     * Widens a selection to whole words, as a reader expects: a handle dragged into the middle of
     * "hundred" takes the whole word.
     *
     * A selection made from touch points doesn't report where it sits in the page's text, so the
     * selected text is looked up there, and each place it occurs is checked against where the
     * selection is on the page. Falls back to the selection as made if nothing lines up.
     */
    @RequiresApi(35)
    private fun snapToWords(page: PdfRenderer.Page, selection: PageSelection): PageSelection = runCatching {
        val text = page.textContents.joinToString("") { it.text }
        val chosen = selection.selectedTextContents.joinToString("") { it.text }
        if (chosen.isBlank()) return selection
        fun firstBox(s: PageSelection?) = s?.selectedTextContents?.firstNotNullOfOrNull { it.bounds.firstOrNull() }
        fun select(from: Int, to: Int) = page.selectContent(SelectionBoundary(from), SelectionBoundary(to))
        val box = firstBox(selection) ?: return selection
        var from = -1
        var at = text.indexOf(chosen)
        var tries = 0
        while (at >= 0 && tries++ < 12) {
            val probe = firstBox(select(at, at + chosen.length))
            if (probe != null && abs(probe.left - box.left) < 2f && abs(probe.top - box.top) < 2f) {
                from = at
                break
            }
            at = text.indexOf(chosen, at + 1)
        }
        if (from < 0) return selection
        var to = from + chosen.length
        fun word(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '\u2019'
        while (from > 0 && word(text[from - 1]) && word(text[from])) from--
        while (to in 1 until text.length && word(text[to - 1]) && word(text[to])) to++
        if (to - from == chosen.length) return selection
        val snapped = select(from, to) ?: return selection
        val after = snapped.selectedTextContents.joinToString("") { it.text }
        if (after.contains(chosen.trim())) snapped else selection
    }.getOrDefault(selection)

    suspend fun close() = lock.withLock {
        if (closed) return@withLock
        closed = true
        renderer.close()
        descriptor.close()
    }

    companion object {
        /** Selecting text uses the same Android 15 text layer as search. */
        val canSelect: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

        private const val SNIPPET_BEFORE = 40
        private const val SNIPPET_AFTER = 70
        private const val MAX_PAGE_PX = 2048 // about 17 MB per A4 page at most

        /**
         * @throws SecurityException for a password-protected PDF.
         * @throws java.io.IOException if the file is not a PDF the renderer can read.
         */
        fun open(file: File): PdfDocument {
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            return try {
                PdfDocument(descriptor, PdfRenderer(descriptor))
            } catch (e: Exception) {
                descriptor.close()
                throw e
            }
        }
    }
}

/** Selected text on one page, with its line boxes in page points. */
data class PdfSelection(val page: Int, val text: String, val bounds: List<RectF>, val pageWidth: Int, val pageHeight: Int)

/** One search hit: the text around it, and its boxes in page points (the page is [pageWidth] points wide). */
data class PdfMatch(
    val page: Int,
    val before: String,
    val match: String,
    val after: String,
    val bounds: List<RectF>,
    val pageWidth: Int,
)
