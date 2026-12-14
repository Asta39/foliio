package app.folio.data.sources

import org.json.JSONObject

/**
 * Free libraries besides Project Gutenberg. Each one either has books in the public domain or
 * books whose authors chose an open licence, and each lets apps download them without an account.
 */
enum class BookSource(
    val id: String,
    val label: String,
    /** One line for the Search screen. */
    val tagline: String,
    /** The footnote under a book: where it's from and what may be done with it. */
    val about: String,
    val webUrl: String,
) {
    STANDARD_EBOOKS(
        "standardebooks",
        "Standard Ebooks",
        "New releases: classics, carefully edited",
        "From Standard Ebooks, who edit and typeset public-domain books by hand. Public domain in the United States; check the copyright law where you live.",
        "https://standardebooks.org",
    ),
    WIKISOURCE(
        "wikisource",
        "Wikisource",
        "Public-domain texts proofread by volunteers",
        "From English Wikisource, transcribed and proofread by volunteers. The texts are public domain; Wikisource's formatting is CC BY-SA.",
        "https://en.wikisource.org",
    ),
    UNGLUE(
        "unglue",
        "Unglue.it",
        "Modern books their authors made free",
        "From Unglue.it. Shared by its rights holders under the licence shown, which allows free reading and sharing.",
        "https://unglue.it",
    ),
    OAPEN(
        "oapen",
        "OAPEN",
        "Open-access academic books",
        "From the OAPEN Library of open-access academic books, under the licence shown.",
        "https://library.oapen.org",
    ),
    ;

    companion object {
        fun byId(id: String): BookSource? = entries.firstOrNull { it.id == id }
    }
}

/** A book from one of the [BookSource]s, as its feed describes it. */
data class OnlineBook(
    val source: BookSource,
    /** The book's page at its source. Also what identifies it. */
    val webUrl: String,
    val title: String,
    val author: String,
    val coverUrl: String? = null,
    val summary: String? = null,
    /** Where to download it, or null when that's looked up on the book's page (OAPEN). */
    val fileUrl: String? = null,
    /** "epub" or "pdf". */
    val format: String = "epub",
    /** E.g. "CC BY-NC-ND", or null where the source gives none. */
    val license: String? = null,
    val year: String? = null,
) {
    fun toJson(): String = JSONObject().apply {
        put("source", source.id)
        put("webUrl", webUrl)
        put("title", title)
        put("author", author)
        putOpt("coverUrl", coverUrl)
        putOpt("summary", summary)
        putOpt("fileUrl", fileUrl)
        put("format", format)
        putOpt("license", license)
        putOpt("year", year)
    }.toString()

    companion object {
        fun fromJson(json: String): OnlineBook? = runCatching {
            val o = JSONObject(json)
            OnlineBook(
                source = BookSource.byId(o.getString("source")) ?: return null,
                webUrl = o.getString("webUrl"),
                title = o.getString("title"),
                author = o.optString("author"),
                coverUrl = o.optStringOrNull("coverUrl"),
                summary = o.optStringOrNull("summary"),
                fileUrl = o.optStringOrNull("fileUrl"),
                format = o.optString("format", "epub"),
                license = o.optStringOrNull("license"),
                year = o.optStringOrNull("year"),
            )
        }.getOrNull()

        private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else optString(key).ifBlank { null }
    }
}
