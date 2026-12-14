package app.folio.data.catalog

/** One title in the offline catalog. Ids are Project Gutenberg numbers. */
data class CatalogBook(
    val id: Int,
    val title: String,
    /** Display form, e.g. "Jane Austen". */
    val author: String,
    val language: String,
    val subjects: List<String>,
    val shelves: List<String>,
    /** Feature tags used by the recommender: "a:", "s:", "b:", "l:", "e:" prefixes. */
    val tags: List<String>,
    val downloads: Int,
    /** Week-over-week download growth, from the weekly catalog job. 0 when unknown. */
    val trend: Double,
    val hasAudio: Boolean,
) {
    val coverUrl: String get() = "https://www.gutenberg.org/cache/epub/$id/pg$id.cover.medium.jpg"
    val epubUrl: String get() = gutenbergEpubUrl(id)
    val webUrl: String get() = "https://www.gutenberg.org/ebooks/$id"
}

/** A LibriVox recording. Audio files stay on LibriVox/Internet Archive; we only link to them. */
data class Audiobook(
    val id: Int,
    val title: String,
    val author: String,
    val gutenbergId: Int?,
    val librivoxUrl: String,
    val rssUrl: String?,
    val zipUrl: String?,
    val totalSeconds: Int,
)

/** Where Project Gutenberg serves a book's EPUB (with images). */
fun gutenbergEpubUrl(id: Int): String = "https://www.gutenberg.org/ebooks/$id.epub3.images"
