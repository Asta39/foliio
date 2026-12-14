package app.folio.audio

import app.folio.data.Http
import java.io.File
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Element

/** One section of a LibriVox recording: a chapter, letter or poem, as its own MP3. */
data class AudioChapter(val title: String, val url: String, val seconds: Int)

/**
 * Chapter lists come from each recording's LibriVox podcast feed. The MP3s themselves are
 * streamed from the Internet Archive when played. Feeds are cached so a book opens offline
 * once its chapters have been listed.
 */
object LibriVoxFeed {

    suspend fun chapters(rssUrl: String, cacheDir: File, audiobookId: Int): List<AudioChapter> = withContext(Dispatchers.IO) {
        val cached = File(cacheDir, "feed-$audiobookId.xml")
        val fresh = cached.exists() && System.currentTimeMillis() - cached.lastModified() < MAX_AGE_MILLIS
        if (!fresh) {
            cacheDir.mkdirs()
            runCatching { Http.download(rssUrl.replace("http://", "https://"), cached) }
                .onFailure { if (!cached.exists()) throw it } // an old copy beats nothing when offline
        }
        cached.inputStream().use(::parse)
    }

    /** Reads the `<item>`s of a podcast feed. */
    fun parse(input: InputStream): List<AudioChapter> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            // Feeds are fetched from the web: never resolve external entities. Android's parser
            // doesn't resolve them anyway and rejects this switch, so it's best effort.
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val doc = factory.newDocumentBuilder().parse(input)
        val items = doc.getElementsByTagName("item")
        return (0 until items.length).mapNotNull { i ->
            val item = items.item(i) as Element
            val url = item.first("enclosure")?.getAttribute("url")?.takeIf { it.isNotBlank() }
                ?: item.first("media:content")?.getAttribute("url")?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            AudioChapter(
                title = item.first("title")?.textContent?.trim().orEmpty().ifEmpty { "Section ${i + 1}" },
                // The Internet Archive serves these over https; some feeds still list http.
                url = url.replace("http://", "https://"),
                seconds = parseDuration(item.first("itunes:duration")?.textContent),
            )
        }
    }

    /** "00:29:24", "29:24" or plain seconds. 0 when missing. */
    fun parseDuration(raw: String?): Int {
        val parts = raw?.trim()?.split(':')?.map { it.trim().toIntOrNull() ?: return 0 } ?: return 0
        return parts.fold(0) { total, part -> total * 60 + part }
    }

    private fun Element.first(tag: String): Element? = getElementsByTagName(tag).item(0) as? Element

    private const val MAX_AGE_MILLIS = 30L * 24 * 60 * 60 * 1000
}
