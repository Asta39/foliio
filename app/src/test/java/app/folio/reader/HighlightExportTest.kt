package app.folio.reader

import app.folio.data.user.Highlight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightExportTest {
    private fun h(id: Long, text: String, progression: Double, chapter: String?, note: String? = null) =
        Highlight(id = id, bookId = 1, locatorJson = "{}", text = text, note = note, color = 0, progression = progression, chapter = chapter, createdAt = 0)

    @Test fun groupsByChapterInReadingOrder() {
        val md = HighlightExport.markdown(
            "The Invisible Man", "H. G. Wells",
            listOf(
                h(2, "a violent sneeze", 0.2, "Chapter V"),
                h(1, "in the stillness that comes before the dawn", 0.1, "Chapter V", note = "Dawn as the quietest hour"),
                h(3, "Mr. Bunting thought it over", 0.05, "Chapter IV"),
            ),
        )
        assertTrue(md.startsWith("# The Invisible Man\nH. G. Wells\n\n3 highlights, 1 note"))
        val iv = md.indexOf("## Chapter IV")
        val v = md.indexOf("## Chapter V\n")
        assertTrue(iv in 0 until v)
        assertEquals(1, Regex("## Chapter V\n").findAll(md).count())
        assertTrue(md.indexOf("> in the stillness") < md.indexOf("> a violent sneeze"))
        assertTrue(md.contains("**Note:** Dawn as the quietest hour"))
    }

    @Test fun fileNameDropsUnsafeCharacters() {
        assertEquals("Sense and Sensibility A Novel – Highlights.md", HighlightExport.fileName("Sense and Sensibility: A Novel"))
    }
}
