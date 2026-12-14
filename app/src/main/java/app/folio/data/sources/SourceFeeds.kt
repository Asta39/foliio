package app.folio.data.sources

import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.json.JSONObject
import org.w3c.dom.Element

/**
 * Reads each library's feed into [OnlineBook]s. Pure functions over the raw responses, so they're
 * tested against saved copies; [OnlineSources] does the fetching.
 */
object SourceFeeds {

    /** A page of results and, for feeds that have more, where the next page is. */
    data class Page(val books: List<OnlineBook>, val next: String?)

    /** Standard Ebooks' New Releases Atom feed: the one feed they open to everyone. */
    fun standardEbooks(xml: InputStream): List<OnlineBook> = entries(xml).mapNotNull { e ->
        val epub = e.children("link").firstOrNull { it.getAttribute("rel") == "enclosure" && it.getAttribute("type") == "application/epub+zip" }
            ?: return@mapNotNull null
        OnlineBook(
            source = BookSource.STANDARD_EBOOKS,
            webUrl = e.text("id") ?: return@mapNotNull null,
            title = e.text("title") ?: return@mapNotNull null,
            author = authors(e),
            coverUrl = e.children("media:thumbnail").firstOrNull()?.getAttribute("url")?.ifBlank { null },
            summary = e.text("summary"),
            fileUrl = epub.getAttribute("href"),
            license = "Public domain",
            year = e.text("published")?.take(4),
        )
    }

    /** Unglue.it's OPDS acquisition feeds. Books offered only as a web page are left out. */
    fun unglue(xml: InputStream): Page {
        val root = document(xml)
        val books = root.children("entry").mapNotNull { e ->
            val acquisitions = e.children("link").filter { it.getAttribute("rel").startsWith("http://opds-spec.org/acquisition") }
            val file = acquisitions.firstOrNull { it.getAttribute("type") == "application/epub+zip" }
                ?: acquisitions.firstOrNull { it.getAttribute("type") == "application/pdf" }
                ?: return@mapNotNull null
            val cover = e.children("link").firstOrNull { it.getAttribute("rel") == "http://opds-spec.org/image" }
                ?.getAttribute("href")?.takeIf { it.startsWith("http") }
            OnlineBook(
                source = BookSource.UNGLUE,
                webUrl = e.text("id") ?: return@mapNotNull null,
                title = e.text("title") ?: return@mapNotNull null,
                author = authors(e),
                coverUrl = cover,
                summary = e.text("content")?.let(::plainText)?.ifBlank { null },
                fileUrl = file.getAttribute("href"),
                format = if (file.getAttribute("type") == "application/pdf") "pdf" else "epub",
                license = file.getAttribute("dcterms:rights").takeUnless { it.isBlank() || it == "None" },
                year = e.text("dcterms:issued"),
            )
        }
        val next = root.children("link").firstOrNull { it.getAttribute("rel") == "next" }?.getAttribute("href")?.ifBlank { null }
        return Page(books, next)
    }

    /** WS Export's OPDS list of English Wikisource books marked ready for export: complete and proofread. */
    fun wikisourceReady(xml: InputStream): List<OnlineBook> = entries(xml).mapNotNull { e ->
        val epub = e.children("link").firstOrNull { it.getAttribute("rel") == "http://opds-spec.org/acquisition" && it.getAttribute("type") == "application/epub+zip" }
            ?: return@mapNotNull null
        OnlineBook(
            source = BookSource.WIKISOURCE,
            webUrl = e.text("id") ?: return@mapNotNull null,
            title = e.text("title") ?: return@mapNotNull null,
            author = authors(e),
            fileUrl = epub.getAttribute("href"),
            license = "Public domain",
            year = e.text("dcterms:issued"),
        )
    }

    /**
     * English Wikisource search results (generator=search with each page's header), keeping only
     * whole works: not chapters (subpages), not lists of editions, not pages without an author.
     */
    fun wikisourceSearch(json: String): List<OnlineBook> {
        val pages = JSONObject(json).optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
        return (0 until pages.length()).map { pages.getJSONObject(it) }
            .sortedBy { it.optInt("index") }
            .mapNotNull { page ->
                val title = page.optString("title")
                if ('/' in title || page.optJSONObject("pageprops")?.has("disambiguation") == true) return@mapNotNull null
                val header = page.optJSONArray("revisions")?.optJSONObject(0)
                    ?.optJSONObject("slots")?.optJSONObject("main")?.optString("content").orEmpty()
                if (VERSIONS.containsMatchIn(header)) return@mapNotNull null
                val author = headerField(header, "author")?.let(::wikiText)?.ifBlank { null } ?: return@mapNotNull null
                OnlineBook(
                    source = BookSource.WIKISOURCE,
                    webUrl = wikisourceUrl(title),
                    title = title,
                    author = author,
                    fileUrl = wsExportUrl(title),
                    license = "Public domain",
                    year = headerField(header, "year")?.let(::wikiText)?.ifBlank { null },
                )
            }
    }

    /** OAPEN's OpenSearch results. Files are found later, from each book's record ([oapenFiles]). */
    fun oapenSearch(xml: InputStream): List<OnlineBook> = entries(xml).mapNotNull { e ->
        val url = e.text("id")?.takeIf { "/handle/" in it } ?: return@mapNotNull null
        val title = e.text("title")?.takeUnless { it == "Untitled" } ?: return@mapNotNull null
        // The summary is "Title\nSurname, Name; Surname, Name\nSubtitle or subjects".
        val lines = e.children("summary").firstOrNull()?.textContent?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val people = lines.getOrNull(1)?.takeIf { ',' in it && lines.size >= 2 }
        val author = authors(e).ifBlank { people?.let(::oapenNames).orEmpty() }
        OnlineBook(
            source = BookSource.OAPEN,
            webUrl = url,
            title = title,
            author = author,
            summary = lines.drop(2).joinToString(" ").ifBlank { null },
            year = e.text("published")?.take(4),
        )
    }

    /** What a book's OAPEN record (OAI-PMH, xoai format) says about its file, licence and cover. */
    data class OapenFiles(val fileUrl: String?, val format: String, val license: String?, val coverUrl: String?, val summary: String?)

    fun oapenFiles(xml: InputStream): OapenFiles {
        val root = document(xml)
        val bundles = root.getElementsByTagName("element").asList()
            .filter { it.getAttribute("name") == "bundle" }
            .associateBy { b -> b.children("field").firstOrNull { it.getAttribute("name") == "name" }?.textContent?.trim() }
        fun bitstreams(bundle: String?) = bundles[bundle]?.getElementsByTagName("element")?.asList()
            ?.filter { it.getAttribute("name") == "bitstream" }
            ?.map { bs -> bs.children("field").associate { it.getAttribute("name") to it.textContent.trim() } }
            .orEmpty()
        val originals = bitstreams("ORIGINAL")
        val file = originals.firstOrNull { it["format"] == "application/epub+zip" } ?: originals.firstOrNull { it["format"] == "application/pdf" }
        val abstract = root.getElementsByTagName("element").asList().firstOrNull { it.getAttribute("name") == "abstract" }
            ?.getElementsByTagName("field")?.asList()?.firstOrNull { it.getAttribute("name") == "value" }?.textContent?.trim()
        return OapenFiles(
            fileUrl = file?.get("url"),
            format = if (file?.get("format") == "application/pdf") "pdf" else "epub",
            license = file?.get("rights")?.takeUnless { it.isBlank() || it.equals("All rights reserved", ignoreCase = true) }?.replace('-', ' '),
            coverUrl = bitstreams("THUMBNAIL").firstOrNull()?.get("url"),
            summary = abstract?.ifBlank { null },
        )
    }

    fun wikisourceUrl(title: String): String = "https://en.wikisource.org/wiki/" + pageName(title)
    fun wsExportUrl(title: String): String = "https://ws-export.wmcloud.org/?format=epub&lang=en&page=" + pageName(title)
    private fun pageName(title: String): String = java.net.URLEncoder.encode(title.replace(' ', '_'), "UTF-8")

    /** The OAI-PMH identifier for an OAPEN handle URL. */
    fun oapenRecordUrl(webUrl: String): String? {
        val handle = webUrl.substringAfter("/handle/", "").ifBlank { return null }
        return "https://library.oapen.org/oai/request?verb=GetRecord&metadataPrefix=xoai&identifier=oai:library.oapen.org:$handle"
    }

    /** "Cooley, Mackenzie; Wu, Huiyi" to "Mackenzie Cooley, Huiyi Wu". */
    internal fun oapenNames(list: String): String = list.split(';').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") { name ->
        val (last, first) = name.split(',', limit = 2).map { it.trim() } + ""
        if (first.isBlank()) last else "$first $last"
    }

    /** Text with its HTML tags and entities taken out. */
    internal fun plainText(html: String): String =
        decodeEntities(html.replace(Regex("<[^>]+>"), " "))
            .replace('\u00A0', ' ')
            .replace(Regex("\\s+"), " ").trim()

    private val NAMED_ENTITIES = mapOf(
        "nbsp" to "\u00A0", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "ndash" to "\u2013", "mdash" to "\u2014", "hellip" to "\u2026",
        "lsquo" to "\u2018", "rsquo" to "\u2019", "ldquo" to "\u201C", "rdquo" to "\u201D",
        "laquo" to "\u00AB", "raquo" to "\u00BB", "copy" to "\u00A9", "eacute" to "\u00E9",
    )

    /**
     * HTML character references in a description: named ones feeds use, and numeric ones. Feeds
     * sometimes escape twice (Unglue.it's "&amp;ndash;"), so "&amp;" goes last, once.
     */
    internal fun decodeEntities(text: String): String =
        text.replace(Regex("""&(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z]+);""")) { m ->
            val name = m.groupValues[1]
            when {
                name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                name.startsWith("#") -> name.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                name == "amp" -> "&amp;"
                else -> NAMED_ENTITIES[name]
            } ?: m.value
        }.let { once ->
            // A second pass for "&amp;ndash;": after the first, "&amp;" is still "&amp;".
            once.replace(Regex("""&amp;(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z]+);""")) { m -> decodeEntities("&" + m.groupValues[1] + ";").let { if (it == "&amp;") "&" else it } }
                .replace("&amp;", "&")
        }

    /** A field of Wikisource's {{header}} template, e.g. "author". */
    internal fun headerField(wikitext: String, name: String): String? =
        Regex("""\|\s*$name\s*=\s*([^|\n}]*)""", RegexOption.IGNORE_CASE).find(wikitext)?.groupValues?.get(1)?.trim()

    /** "[[Author:Mary Shelley|Mary Shelley]]" to "Mary Shelley"; templates and markup dropped. */
    internal fun wikiText(value: String): String =
        value.replace(Regex("""\[\[(?:[^|\]]*\|)?([^\]]*)]]"""), "$1")
            .replace(Regex("""\{\{[^}]*\}\}"""), "") // Android's regex engine needs the closing braces escaped
            .replace("'''", "").replace("''", "")
            .trim()

    private val VERSIONS = Regex("""\{\{\s*(versions|translations|disambiguation)""", RegexOption.IGNORE_CASE)

    // ---- XML helpers. Namespace prefixes are kept in names ("media:thumbnail"): feeds use fixed ones.

    private fun document(xml: InputStream): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        return factory.newDocumentBuilder().parse(xml).documentElement
    }

    private fun entries(xml: InputStream): List<Element> = document(xml).children("entry")

    private fun Element.children(tag: String): List<Element> {
        val out = ArrayList<Element>()
        var node = firstChild
        while (node != null) {
            if (node is Element && node.tagName == tag) out += node
            node = node.nextSibling
        }
        return out
    }

    private fun Element.text(tag: String): String? = children(tag).firstOrNull()?.textContent?.replace(Regex("\\s+"), " ")?.trim()?.ifBlank { null }

    /**
     * Where a "your download has started" page sends the browser, if [html] is one: the target of
     * its `<meta http-equiv="refresh">`, resolved against [pageUrl]. Standard Ebooks answers a file
     * link with such a page (a thank-you and a donation appeal) and hands out the file from there.
     * Only a link on the same site counts, so a page can't send Folio somewhere else.
     */
    fun forwardedDownload(html: String, pageUrl: String): String? {
        val tag = Regex("""<meta\b[^>]*http-equiv\s*=\s*["']?refresh["']?[^>]*>""", RegexOption.IGNORE_CASE).find(html)?.value ?: return null
        val content = Regex("""content\s*=\s*(["'])(.*?)\1""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(2) ?: return null
        val target = Regex("""url\s*=\s*['"]?([^'"\s]+)""", RegexOption.IGNORE_CASE).find(content)?.groupValues?.get(1)
            ?.replace("&amp;", "&") ?: return null
        val base = runCatching { java.net.URI(pageUrl) }.getOrNull() ?: return null
        val resolved = runCatching { base.resolve(target) }.getOrNull() ?: return null
        return resolved.toString().takeIf { resolved.scheme == "https" && resolved.host.equals(base.host, ignoreCase = true) }
    }

    private fun authors(entry: Element): String =
        entry.children("author").mapNotNull { it.text("name") }.joinToString(", ")

    private fun org.w3c.dom.NodeList.asList(): List<Element> = (0 until length).mapNotNull { item(it) as? Element }
}
