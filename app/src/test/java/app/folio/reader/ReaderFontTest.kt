package app.folio.reader

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderFontTest {
    @Test
    fun `saved choices keep their meaning`() {
        // 0, 1 and 2 are in people's preferences from before the bundled fonts: Book, Serif, Sans.
        assertEquals(ReaderFont.Book, ReaderFont.byId(0))
        assertEquals(ReaderFont.Literata, ReaderFont.byId(1))
        assertEquals(ReaderFont.Inter, ReaderFont.byId(2))
        assertEquals(ReaderFont.SourceSerif, ReaderFont.byId(3))
        assertEquals(ReaderFont.Book, ReaderFont.byId(99))
    }

    @Test
    fun `ids are unique`() {
        assertEquals(ReaderFont.entries.size, ReaderFont.entries.map { it.id }.toSet().size)
    }

    @Test
    fun `every bundled font has its upright, italic and licence in assets`() {
        val assets = File("src/main/assets")
        ReaderFont.entries.filter { it.family != null }.forEach { font ->
            assertTrue("${font.upright} is missing", File(assets, font.upright!!).isFile)
            assertTrue("${font.italic} is missing", File(assets, font.italic!!).isFile)
            assertTrue("${font.label}'s licence is missing", File(assets, "fonts/${font.file}-OFL.txt").isFile)
        }
    }

    @Test
    fun `book keeps the publisher's fonts`() {
        assertEquals(null, ReaderFont.Book.family)
        assertEquals(null, ReaderFont.Book.upright)
    }
}
