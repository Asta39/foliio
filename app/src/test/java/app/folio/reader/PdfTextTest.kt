package app.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTextTest {
    @Test fun joinsLinesAndHyphenatedWords() {
        val raw = "The quick brown fox jumped over the lazy\ndog and then ran into the exam-\nple forest, which was dark.\n\nA new paragraph starts here and goes on\nfor a while."
        assertEquals(
            listOf(
                "The quick brown fox jumped over the lazy dog and then ran into the example forest, which was dark.",
                "A new paragraph starts here and goes on for a while.",
            ),
            reflowPdfText(raw),
        )
    }

    @Test fun keepsRealHyphens() {
        assertEquals(listOf("A well- Known name"), reflowPdfText("A well-\nKnown name"))
    }

    @Test fun shortSentenceLineEndsParagraph() {
        val raw = "This line is about as long as the others in it.\nThis one is long enough as well to count.\nShort end.\nNext paragraph line here that is long enough."
        assertEquals(3 - 1, reflowPdfText(raw).size)
    }

    @Test fun emptyPageHasNoParagraphs() {
        assertEquals(emptyList<String>(), reflowPdfText("  \n \n"))
    }
}
