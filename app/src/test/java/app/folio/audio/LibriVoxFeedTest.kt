package app.folio.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibriVoxFeedTest {
    @Test
    fun readsChaptersFromARealFeed() {
        val chapters = javaClass.getResourceAsStream("/librivox/feed-52.xml")!!.use(LibriVoxFeed::parse)
        assertEquals(57, chapters.size)
        assertEquals("Letter 1", chapters.first().title)
        assertEquals("https://www.archive.org/download/letters_brides_0709_librivox/letters_of_two_brides_01_debalzac_64kb.mp3", chapters.first().url)
        assertEquals(29 * 60 + 24, chapters.first().seconds)
        assertTrue(chapters.all { it.url.startsWith("https://") && it.url.endsWith(".mp3") })
    }

    @Test
    fun durationsInEveryForm() {
        assertEquals(3 * 3600 + 2 * 60 + 1, LibriVoxFeed.parseDuration(" 03:02:01 "))
        assertEquals(29 * 60 + 24, LibriVoxFeed.parseDuration("29:24"))
        assertEquals(95, LibriVoxFeed.parseDuration("95"))
        assertEquals(0, LibriVoxFeed.parseDuration(null))
        assertEquals(0, LibriVoxFeed.parseDuration("n/a"))
    }

    @Test
    fun skipsItemsWithoutAudioAndUpgradesHttp() {
        val xml = """<?xml version="1.0"?><rss><channel>
            <item><title>No audio</title></item>
            <item><title><![CDATA[Chapter 2]]></title><enclosure url="http://archive.org/a.mp3" type="audio/mpeg"/></item>
            </channel></rss>"""
        val chapters = LibriVoxFeed.parse(xml.byteInputStream())
        assertEquals(listOf(AudioChapter("Chapter 2", "https://archive.org/a.mp3", 0)), chapters)
    }
}
