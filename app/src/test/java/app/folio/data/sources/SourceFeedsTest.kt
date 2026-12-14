package app.folio.data.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each library's parser, against real responses saved in test/resources/sources (trimmed). */
class SourceFeedsTest {
    private fun resource(name: String) = requireNotNull(javaClass.getResourceAsStream("/sources/$name")) { name }

    @Test fun standardEbooksNewReleases() {
        val books = SourceFeeds.standardEbooks(resource("standard-ebooks.xml"))
        assertEquals(3, books.size)
        val first = books.first()
        assertEquals("Overshadowed", first.title)
        assertEquals("Sutton E. Griggs", first.author)
        assertEquals("https://standardebooks.org/ebooks/sutton-e-griggs/overshadowed", first.webUrl)
        // The compatible EPUB, not the "advanced" one or the Kobo one, which come after it.
        assertEquals("https://standardebooks.org/ebooks/sutton-e-griggs/overshadowed/downloads/sutton-e-griggs_overshadowed.epub?source=feed", first.fileUrl)
        assertTrue(first.coverUrl!!.endsWith("cover-thumbnail.jpg"))
        assertEquals("2026", first.year)
        assertNotNull(first.summary)
    }

    @Test fun unglueKeepsDownloadsAndTheNextPage() {
        val page = SourceFeeds.unglue(resource("unglue.xml"))
        assertEquals(10, page.books.size)
        assertEquals("https://unglue.it/api/opds/epub/?order_by=popular&page=1", page.next)
        val warbreaker = page.books.first { it.title == "Warbreaker" }
        assertEquals("Brandon Sanderson", warbreaker.author)
        assertEquals("CC BY-NC-ND", warbreaker.license)
        assertEquals("epub", warbreaker.format)
        assertTrue(warbreaker.fileUrl!!.startsWith("https://unglue.it/download_ebook/"))
    }

    @Test fun unglueLeavesOutWebPagesAndGenericCovers() {
        val books = SourceFeeds.unglue(resource("unglue-mixed.xml")).books
        // "The Phrenological Journal" is only a link to Google Books: there's nothing to download.
        assertFalse(books.any { it.title.startsWith("The Phrenological Journal") })
        val pdf = books.first { it.title.startsWith("Effects of Polyphenol") }
        assertEquals("pdf", pdf.format)
        assertNull("Unglue.it's placeholder isn't a cover", pdf.coverUrl)
    }

    @Test fun wikisourceReadyList() {
        val books = SourceFeeds.wikisourceReady(resource("wikisource-ready.xml"))
        assertEquals(3, books.size)
        val first = books.first()
        assertEquals("’Tis Sixty Years Since", first.title)
        assertEquals("Charles Francis Adams", first.author)
        assertTrue(first.fileUrl!!.startsWith("https://ws-export.wmcloud.org/?lang=en&format=epub&page="))
    }

    @Test fun wikisourceSearchKeepsWholeWorksWithAuthors() {
        val books = SourceFeeds.wikisourceSearch(resource("wikisource-search.json").readBytes().decodeToString())
        val titles = books.map { it.title }
        assertTrue(titles.contains("Frankenstein, or the Modern Prometheus (First Edition, 1818)"))
        // Not the disambiguation page, encyclopedia entries (subpages) or chapters.
        assertFalse(titles.contains("Frankenstein"))
        assertFalse(titles.any { '/' in it })
        val first = books.first { it.title.startsWith("Frankenstein, or the Modern Prometheus (First Edition") }
        assertEquals("Mary Wollstonecraft Shelley", first.author)
        assertEquals("1818", first.year)
        assertEquals(
            "https://ws-export.wmcloud.org/?format=epub&lang=en&page=Frankenstein%2C_or_the_Modern_Prometheus_%28First_Edition%2C_1818%29",
            first.fileUrl,
        )
        // Results stay in Wikisource's order of relevance.
        assertEquals(books.sortedBy { titles.indexOf(it.title) }, books)
    }

    @Test fun oapenSearch() {
        val books = SourceFeeds.oapenSearch(resource("oapen-search.xml"))
        assertFalse("Untitled records are left out", books.any { it.title == "Untitled" })
        val first = books.first()
        assertEquals("Knowing an Empire", first.title)
        assertEquals("Mackenzie Cooley, Huiyi Wu", first.author)
        assertEquals("https://library.oapen.org/handle/20.500.12657/104120", first.webUrl)
        assertNull("Files come from the record", first.fileUrl)
    }

    @Test fun oapenRecordFindsTheEpubLicenceAndCover() {
        val files = SourceFeeds.oapenFiles(resource("oapen-record.xml"))
        assertEquals("https://library.oapen.org/bitstream/20.500.12657/104120/1/9781643150772.epub", files.fileUrl)
        assertEquals("epub", files.format)
        assertEquals("CC BY NC ND", files.license)
        assertTrue(files.coverUrl!!.endsWith(".jpg"))
        assertNotNull(files.summary)
    }

    @Test fun oapenRecordWithoutAFile() {
        val files = SourceFeeds.oapenFiles(resource("oapen-record-nofile.xml"))
        assertNull(files.fileUrl)
        assertNotNull(files.coverUrl)
    }

    @Test fun oapenRecordUrl() {
        assertEquals(
            "https://library.oapen.org/oai/request?verb=GetRecord&metadataPrefix=xoai&identifier=oai:library.oapen.org:20.500.12657/104120",
            SourceFeeds.oapenRecordUrl("https://library.oapen.org/handle/20.500.12657/104120"),
        )
        assertNull(SourceFeeds.oapenRecordUrl("https://library.oapen.org/"))
    }

    @Test fun helpers() {
        assertEquals("Mackenzie Cooley, Huiyi Wu", SourceFeeds.oapenNames("Cooley, Mackenzie; Wu, Huiyi"))
        assertEquals("UNESCO", SourceFeeds.oapenNames("UNESCO"))
        assertEquals("Mary Shelley", SourceFeeds.wikiText("[[Author:Mary Shelley|Mary Shelley]]"))
        assertEquals("Mary Shelley", SourceFeeds.wikiText("[[Mary Shelley]]"))
        assertEquals("Bram Stoker", SourceFeeds.wikiText("[[Author:Bram Stoker|Bram Stoker]] {{sic}}"))
        assertEquals("Jane Austen", SourceFeeds.headerField("{{header\n | title = Emma\n | author = Jane Austen\n}}", "author"))
        assertEquals("A & B", SourceFeeds.plainText("<p>A &amp; <b>B</b></p>"))
    }

    @Test fun onlineBookSurvivesTheBackStack() {
        val book = OnlineBook(BookSource.UNGLUE, "https://unglue.it/api/id/work/1/", "Warbreaker", "Brandon Sanderson", fileUrl = "https://unglue.it/download_ebook/1/", license = "CC BY-NC-ND")
        assertEquals(book, OnlineBook.fromJson(book.toJson()))
        assertNull(OnlineBook.fromJson("{\"source\":\"nowhere\",\"webUrl\":\"x\",\"title\":\"t\"}"))
    }

    private val page = "https://standardebooks.org/ebooks/ann-radcliffe/the-italian/downloads/ann-radcliffe_the-italian.epub?source=feed"

    @Test fun followsTheDownloadPagesRefreshOnTheSameSite() {
        val html = """<head><meta charset="utf-8"/><meta http-equiv="refresh" content="0; url=/ebooks/ann-radcliffe/the-italian/downloads/ann-radcliffe_the-italian.epub?download-token=123.abc&amp;x=1" /></head>"""
        assertEquals(
            "https://standardebooks.org/ebooks/ann-radcliffe/the-italian/downloads/ann-radcliffe_the-italian.epub?download-token=123.abc&x=1",
            SourceFeeds.forwardedDownload(html, page),
        )
    }

    @Test fun ignoresAForwardToAnotherSite() {
        val html = """<meta http-equiv='Refresh' content='0;URL=https://example.com/book.epub'>"""
        assertNull(SourceFeeds.forwardedDownload(html, page))
    }

    @Test fun noRefreshMeansNoForward() {
        assertNull(SourceFeeds.forwardedDownload("<html><body>Not found</body></html>", page))
    }

    @Test fun descriptionsDecodeCharacterReferences() {
        assertEquals("San Francisco\u2013Oakland Bay", SourceFeeds.plainText("San Francisco&ndash;Oakland Bay"))
        assertEquals("San Francisco\u2013Oakland", SourceFeeds.plainText("San Francisco&amp;ndash;Oakland"))
        assertEquals("Tom & Jerry \u2014 \u201Cyes\u201D \u00E9 \u2019", SourceFeeds.plainText("<p>Tom &amp; Jerry &#8212; &ldquo;yes&rdquo; &#xE9; &rsquo;</p>"))
        assertEquals("AT&T", SourceFeeds.plainText("AT&amp;T"))
        assertEquals("&unknown; stays", SourceFeeds.plainText("&unknown; stays"))
    }
}
