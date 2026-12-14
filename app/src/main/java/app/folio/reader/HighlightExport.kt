package app.folio.reader

import app.folio.data.user.Highlight
import java.text.DateFormat
import java.util.Date

/**
 * A book's highlights and notes as Markdown, in reading order and grouped by chapter, for
 * sharing to a notes app or saving as a file. Plain text underneath, so it reads fine anywhere.
 */
object HighlightExport {

    fun markdown(title: String, author: String?, highlights: List<Highlight>, now: Long = System.currentTimeMillis()): String = buildString {
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM)
        append("# ").append(title.trim()).append('\n')
        author?.trim()?.takeIf { it.isNotEmpty() }?.let { append(it).append('\n') }
        append('\n')
        val notes = highlights.count { !it.note.isNullOrBlank() }
        append(plural(highlights.size, "highlight"))
        if (notes > 0) append(", ").append(plural(notes, "note"))
        append(" · exported from Folio on ").append(date.format(Date(now))).append('\n')

        var chapter: String? = null
        highlights.sortedWith(compareBy({ it.progression }, { it.createdAt })).forEach { h ->
            if (h.chapter != null && h.chapter != chapter) {
                chapter = h.chapter
                append("\n## ").append(h.chapter.trim()).append('\n')
            }
            append('\n')
            h.text.trim().lines().forEach { line -> append("> ").append(line.trim()).append('\n') }
            h.note?.trim()?.takeIf { it.isNotEmpty() }?.let { note ->
                append('\n')
                note.lines().forEachIndexed { i, line -> append(if (i == 0) "**Note:** " else "").append(line).append('\n') }
            }
            append('\n').append('*').append(date.format(Date(h.createdAt))).append("*\n")
        }
    }

    /** A file name for the export, without characters file systems reject. */
    fun fileName(title: String): String =
        (title.replace(Regex("""[\\/:*?"<>|]"""), " ").replace(Regex("""\s+"""), " ").trim().take(80).ifEmpty { "Book" }) + " – Highlights.md"

    private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"
}
