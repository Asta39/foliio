package app.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadAloudStartTest {
    private val chapter = """
        <html><body>
          <h2 id="l2">Letter 2</h2>
          <p>${"a".repeat(100)}</p>
          <div><p>${"b".repeat(100)}</p><blockquote><p>${"c".repeat(100)}</p></blockquote></div>
          <p class="end">${"d".repeat(92)}</p>
        </body></html>
    """.trimIndent()
    // Text lengths: heading 8, then 100, 100, 100, 92 = 400 in all.

    @Test fun startOfChapterNeedsNoSelector() {
        assertNull(readAloudStartSelector(chapter, 0.0))
    }

    @Test fun picksTheParagraphContainingThePosition() {
        // 0.3 of 400 = 120: past the heading and the first paragraph (108), inside the "b" one.
        val selector = readAloudStartSelector(chapter, 0.3)!!
        assertEquals("b".repeat(100), org.jsoup.Jsoup.parse(chapter).selectFirst(selector)!!.text())
    }

    @Test fun nestedParagraphsAreFoundInsideTheirQuote() {
        val selector = readAloudStartSelector(chapter, 0.6)!! // 240: inside the quoted "c" paragraph
        assertEquals("c".repeat(100), org.jsoup.Jsoup.parse(chapter).selectFirst(selector)!!.text())
    }

    @Test fun theEndPicksTheLastParagraph() {
        val selector = readAloudStartSelector(chapter, 1.0)!!
        assertEquals("d".repeat(92), org.jsoup.Jsoup.parse(chapter).selectFirst(selector)!!.text())
    }
}

class PlaceSentenceTest {
    // Shaped like Project Gutenberg's XHTML: an empty <a/> before the paragraphs (which an HTML
    // parser would wrap around them) and hard-wrapped, indented text.
    private val chapter = """
        <?xml version="1.0" encoding="utf-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml"><head><title>Letter 4</title></head>
        <body><div class="chapter" id="letter4"><a id="pgepubid00006"/>
        <h2>Letter 4</h2>
        <p>Release date: October 1, 1993 [eBook #84]
                        Most recently updated: February 10, 2026</p>
        <p>About two hours after this occurrence we heard the ground sea, and before
        night the ice broke and freed our ship. We, however, lay to until the morning.</p>
        <p>&#8220;Yes.&#8221; I said. &#8220;Yes.&#8221; he answered, and turned away.</p>
        </div></body></html>
    """.trimIndent()

    private fun element(selector: String) = org.jsoup.Jsoup.parse(chapter, "", org.jsoup.parser.Parser.xmlParser()).selectFirst(selector)

    @Test fun findsTheSentenceAsThePageWritesIt() {
        val place = placeSentence(chapter, "Release date: October 1, 1993 [eBook #84]", " Most recently updated:")!!
        assertEquals("Release date: October 1, 1993 [eBook #84]", place.sentence)
        // The page's own whitespace, not the collapsed version.
        assert(place.after.startsWith("\n   ") && place.after.trimStart().startsWith("Most recently")) { place.after }
        assertEquals(32, place.after.length)
        assertEquals("", place.before)
        assertEquals(element(place.selector)!!.text().take(12), "Release date")
    }

    @Test fun hardWrappedSentenceKeepsItsLineBreak() {
        val place = placeSentence(chapter, "About two hours after this occurrence we heard the ground sea, and before night the ice broke and freed our ship.", ". We, however")!!
        assert(place.sentence.contains("before\n")) { place.sentence }
        assertEquals(" We, however, lay to until the m", place.after)
    }

    @Test fun selectorWorksInTheXhtmlPage() {
        // The selector Readium makes (from an HTML parse) is "#pgepubid00006 > a > p…", which
        // matches nothing in the real page. Ours has to.
        val place = placeSentence(chapter, "Most recently updated: February 10, 2026", null)!!
        assertEquals("p", element(place.selector)!!.tagName())
        assert(!place.selector.contains("a >")) { place.selector }
    }

    @Test fun followingTextPicksTheRightRepeat() {
        val place = placeSentence(chapter, "“Yes.”", " he answered")!!
        assert(place.before.endsWith("I said. ")) { place.before }
    }

    @Test fun missingSentenceGivesNothing() {
        assertNull(placeSentence(chapter, "Call me Ishmael.", null))
    }
}
