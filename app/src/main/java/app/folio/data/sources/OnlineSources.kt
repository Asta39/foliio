package app.folio.data.sources

import app.folio.data.Http
import java.net.URLEncoder
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fetches the free libraries' lists and searches. Nothing is sent until the reader opens a
 * library or asks to search them; results are kept for as long as Folio is open.
 */
class OnlineSources {
    private val lock = Mutex()
    private var newReleases: List<OnlineBook>? = null
    private var wikisourceReady: List<OnlineBook>? = null

    /** Standard Ebooks' latest releases (about 15): their only feed open without a membership. */
    suspend fun standardEbooks(): List<OnlineBook> = lock.withLock {
        newReleases ?: Http.get("https://standardebooks.org/feeds/atom/new-releases", SourceFeeds::standardEbooks).also { newReleases = it }
    }

    /** Wikisource's finished, proofread books (about 700), A to Z. */
    suspend fun wikisourceReady(): List<OnlineBook> = lock.withLock {
        wikisourceReady ?: Http.get("https://ws-export.wmcloud.org/opds/en/Ready_for_export.xml", SourceFeeds::wikisourceReady)
            .sortedBy { it.title.lowercase().removePrefix("the ").removePrefix("a ") }
            .also { wikisourceReady = it }
    }

    /** One page of Unglue.it's most popular free EPUBs; pass the previous page's `next` for more. */
    suspend fun unglue(next: String? = null): SourceFeeds.Page =
        Http.get(next ?: "https://unglue.it/api/opds/epub/?order_by=popular", SourceFeeds::unglue)

    suspend fun searchWikisource(query: String): List<OnlineBook> {
        val url = "https://en.wikisource.org/w/api.php?action=query&format=json&formatversion=2" +
            "&generator=search&gsrnamespace=0&gsrlimit=30&gsrsearch=" + encode(query) +
            "&prop=revisions%7Cpageprops&rvprop=content&rvslots=main&rvsection=0&ppprop=disambiguation"
        return Http.get(url) { SourceFeeds.wikisourceSearch(it.readBytes().decodeToString()) }
    }

    suspend fun searchOapen(query: String): List<OnlineBook> =
        Http.get("https://library.oapen.org/open-search/discover?format=atom&rpp=20&query=" + encode(query), SourceFeeds::oapenSearch)

    /** An OAPEN book with its file, licence and cover filled in from its record. */
    suspend fun withOapenFiles(book: OnlineBook): OnlineBook {
        val url = SourceFeeds.oapenRecordUrl(book.webUrl) ?: return book
        val files = Http.get(url, SourceFeeds::oapenFiles)
        return book.copy(
            fileUrl = files.fileUrl,
            format = files.format,
            license = files.license ?: book.license,
            coverUrl = files.coverUrl ?: book.coverUrl,
            summary = files.summary ?: book.summary,
        )
    }

    private fun encode(s: String) = URLEncoder.encode(s.trim(), "UTF-8")
}
