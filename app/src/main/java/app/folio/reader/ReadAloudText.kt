package app.folio.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

private const val BLOCKS = "p, h1, h2, h3, h4, h5, h6, li, blockquote, pre, dt, dd, td, figcaption"

/**
 * A CSS selector for the paragraph at [progression] (0..1) through a chapter, by share of its
 * text. Readium's read-aloud iterator starts from a CSS selector but ignores progression, so
 * without this it would always begin at the top of the chapter.
 *
 * Parsed as HTML on purpose: the selector is read by Readium's iterator, which parses chapters
 * with jsoup's HTML parser too, so the two agree even where HTML and XHTML parsing differ.
 */
fun readAloudStartSelector(html: String, progression: Double): String? {
    if (progression <= 0.0) return null
    val body = Jsoup.parse(html).body()
    // Innermost blocks only, so a <blockquote> around paragraphs isn't counted twice.
    val blocks = body.select(BLOCKS).filter { block -> block.hasText() && block.select(BLOCKS).none { it !== block } }
    if (blocks.isEmpty()) return null
    val lengths = blocks.map { it.text().length }
    val target = progression.coerceAtMost(1.0) * lengths.sum()
    var end = 0
    val index = lengths.indexOfFirst { end += it; end > target }.takeIf { it >= 0 } ?: blocks.lastIndex
    return blocks[index].selector()
}

private fun Element.selector(): String = runCatching { cssSelector() }.getOrNull() ?: tagName()

/** [locator] with a CSS selector for where to start reading, when one can be worked out. */
suspend fun Publication.readAloudStart(locator: Locator): Locator {
    val progression = locator.locations.progression ?: return locator
    val resource = get(locator.href) ?: return locator
    val html = try {
        resource.read().getOrNull()?.decodeToString()
    } finally {
        resource.close()
    } ?: return locator
    val selector = readAloudStartSelector(html, progression) ?: return locator
    return locator.copy(locations = locator.locations.copy(otherLocations = locator.locations.otherLocations + ("cssSelector" to selector)))
}

private const val CONTEXT = 32
private const val GO_CONTEXT = 16

/** Where a spoken sentence sits on the page, in the page's own text, whitespace and all. */
data class PagePlace(val selector: String, val before: String, val sentence: String, val after: String)

/**
 * Finds [sentence] (as Readium's read-aloud iterator gives it, whitespace collapsed) in a chapter,
 * as the WebView sees it.
 *
 * Readium's own locator for the sentence doesn't fit the page: its CSS selector comes from an HTML
 * parse, where an empty `<a id="…"/>` swallows the paragraphs after it, so the selector can point
 * nowhere in the XHTML page; and its surrounding text has collapsed whitespace, which the page's
 * fuzzy matcher then prefers to line up with, sliding the highlight along the line. This parses the
 * chapter as XML, like the WebView, and returns the paragraph's selector with the sentence and its
 * neighbours copied from the page text exactly. [after] (Readium's following text) picks between
 * paragraphs that repeat the same sentence.
 */
fun placeSentence(xhtml: String, sentence: String, after: String?): PagePlace? {
    val words = sentence.trim().split(WHITESPACE).filter { it.isNotEmpty() }
    if (words.isEmpty()) return null
    // \\s* rather than \\s+: a line break in the page can be a <br/> with no whitespace at all.
    val pattern = Regex(words.joinToString("\\s*") { Regex.escape(it) })
    val doc = Jsoup.parse(xhtml, "", Parser.xmlParser())
    val body = doc.selectFirst("body") ?: return null
    val holders = body.select("*").filter { pattern.containsMatchIn(it.wholeText()) }
    // The innermost elements holding the whole sentence.
    val innermost = holders.filter { el -> holders.none { it !== el && it.parents().contains(el) } }
    val next = after?.trim()?.split(WHITESPACE)?.filter { it.isNotEmpty() }?.take(3).orEmpty()
    val nextPattern = next.takeIf { it.isNotEmpty() }?.let { w -> Regex("^\\W*" + w.joinToString("\\s*") { Regex.escape(it) }) }
    val found = innermost.ifEmpty { listOf(body) }.flatMap { el -> pattern.findAll(el.wholeText()).map { el to it }.toList() }
    fun followedByNext(el: Element, m: MatchResult) =
        nextPattern?.containsMatchIn(el.wholeText().substring(m.range.last + 1).trimStart()) == true
    val (element, match) = found.firstOrNull { (el, m) -> followedByNext(el, m) } ?: found.firstOrNull() ?: return null
    val text = element.wholeText()
    val start = match.range.first
    val end = match.range.last + 1
    return PagePlace(
        selector = element.selector(),
        before = text.substring(maxOf(0, start - CONTEXT), start),
        sentence = text.substring(start, end),
        after = text.substring(end, minOf(text.length, end + CONTEXT)),
    )
}

private val WHITESPACE = Regex("\\s+")

/**
 * Turns Readium's read-aloud locations into ones the page understands (see [placeSentence]),
 * reading each chapter once.
 */
class SentencePlacer(private val publication: Publication) {
    private var cachedHref: String? = null
    private var cachedHtml: String? = null

    /** The sentence to highlight, and where to turn to so its first word is on screen. */
    data class Placed(val mark: Locator, val go: Locator)

    suspend fun place(utterance: Locator): Placed {
        val highlight = utterance.text.highlight
        val html = highlight?.let { chapter(utterance) }
        val place = html?.let { runCatching { placeSentence(it, highlight, fixedAfterText(highlight, utterance.text.after)) }.getOrNull() }
        if (place == null) {
            // Not found: the sentence alone, no selector, is the safest thing to match.
            val bare = utterance.copy(
                locations = utterance.locations.copy(otherLocations = utterance.locations.otherLocations - "cssSelector"),
                text = Locator.Text(highlight = highlight?.trim()),
            )
            return Placed(mark = bare, go = utterance)
        }
        val locations = utterance.locations.copy(otherLocations = utterance.locations.otherLocations + ("cssSelector" to place.selector))
        return Placed(
            mark = utterance.copy(locations = locations, text = Locator.Text(before = place.before, highlight = place.sentence, after = place.after)),
            // Readium turns to a text anchor only when the locator has a highlight (otherwise it
            // falls back to the paragraph's selector, whose first line can be pages earlier).
            // The anchor sits between "before" and "highlight", the sentence's first word. Kept
            // short, as the page compares this text against every position in the chapter.
            go = utterance.copy(locations = locations, text = Locator.Text(before = place.before.takeLast(GO_CONTEXT), highlight = place.sentence.take(GO_CONTEXT))),
        )
    }

    private suspend fun chapter(locator: Locator): String? {
        val href = locator.href.toString()
        if (href == cachedHref) return cachedHtml
        val resource = publication.get(locator.href) ?: return null
        val html = try {
            resource.read().getOrNull()?.decodeToString()
        } finally {
            resource.close()
        }
        cachedHref = href
        cachedHtml = html
        return html
    }
}
