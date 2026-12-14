package app.folio.recommend

import app.folio.data.catalog.CatalogBook
import app.folio.data.catalog.CatalogStore
import app.folio.data.user.EventType
import app.folio.data.user.LibraryBook
import app.folio.data.user.ReadingEvent
import app.folio.data.user.UserDatabase
import app.folio.recommend.Recommender.Kind
import app.folio.recommend.Recommender.Signal
import java.util.Locale

/** What Home shows. Each shelf is a different way into the catalog. */
data class HomeShelves(
    val forYou: List<Recommendation>,
    val isPersonal: Boolean,
    val becauseYouRead: Pair<String, List<CatalogBook>>?,
    val curated: List<Pair<CuratedShelf, List<CatalogBook>>> = emptyList(),
    val trending: List<CatalogBook>,
    val browse: List<String>,
)

data class Recommendation(val book: CatalogBook, val reason: Recommender.Reason)

/**
 * Glue between the stored data (Room events + offline catalog) and the pure [Recommender].
 * Everything runs on the phone.
 */
class HomeFeed(
    private val catalog: CatalogStore,
    private val db: UserDatabase,
    private val recommender: Recommender = Recommender(),
    private val deviceLanguage: () -> String = { Locale.getDefault().language },
    /** Signals before this time are ignored ("Reset recommendations" keeps reading history for goals). */
    private val resetAt: () -> Long = { 0L },
) {
    suspend fun build(now: Long = System.currentTimeMillis()): HomeShelves {
        val library = db.library().all()
        val events = db.events().since(maxOf(now - 2 * 365 * DAY, resetAt()))
        val signals = signals(events, library, now)

        val signalIds = signals.map { it.itemId }.toSet()
        val signalBooks = catalog.books(signalIds).associateBy { it.id }
        val items = signalBooks.mapValues { it.value.toItem() }
        val owned = library.mapNotNull { it.catalogId }.toSet()
        val profile = recommender.profile(signals, items, now, owned)

        // Recommend in the languages this person reads: the phone's, plus any they have opened.
        // Search still covers every language.
        val languages = (signalBooks.values.map { it.language } + deviceLanguage()).filter { it.isNotBlank() }.toSet()
        val popular = catalog.popular(300).filter { it.language in languages }
        val candidates = if (profile.isEmpty) emptyList() else catalog.candidatesFor(profile.topTags(60), 1500, languages)
        val pool = (candidates + popular).associateBy { it.id }

        val picks = recommender.forYou(
            profile = profile,
            candidates = candidates.map { it.toItem() },
            popular = popular.map { it.toItem() },
            count = 20,
            seed = now / DAY,
        ) { id -> signalBooks[id]?.title }

        val because = profile.anchors.firstNotNullOfOrNull { signalBooks[it] }?.let { anchor ->
            val near = recommender.similarTo(anchor.toItem(), candidates.map { it.toItem() }, profile.excluded, 12)
            (anchor.title to near.mapNotNull { pool[it.id] }).takeIf { it.second.size >= 3 }
        }

        // Each work appears on one shelf only, in one edition: the cover zoom needs one cover per
        // book on screen, and two editions of Jekyll and Hyde on one page look like a mistake.
        fun work(book: CatalogBook) = Recommender.workKey(book.toItem())
        val ownedWorks = signalBooks.values.mapTo(HashSet(), ::work)
        val forYou = picks.mapNotNull { p -> pool[p.item.id]?.let { Recommendation(it, p.reason) } }
        val shown = forYou.mapTo(HashSet()) { work(it.book) }
        val becauseShelf = because?.let { (title, books) ->
            (title to books.filter { shown.add(work(it)) }).takeIf { it.second.size >= 3 }
        }
        val curated = CuratedShelves.all.mapNotNull { shelf ->
            val books = catalog.books(shelf.ids).filter { work(it) !in ownedWorks && shown.add(work(it)) }
            (shelf to books).takeIf { books.size >= 3 }
        }
        val trending = catalog.trending(120)
            .filter { it.language in languages && it.id !in owned && work(it) !in ownedWorks && shown.add(work(it)) }
            .take(20)

        return HomeShelves(
            forYou = forYou,
            isPersonal = !profile.isEmpty,
            becauseYouRead = becauseShelf,
            curated = curated,
            trending = trending,
            browse = catalog.topShelves(12),
        )
    }

    suspend fun moreLikeThis(book: CatalogBook, count: Int = 12): List<CatalogBook> {
        val languages = setOf(book.language, deviceLanguage()).filter { it.isNotBlank() }
        val pool = catalog.candidatesFor(book.tags.filterNot { it.startsWith("l:") }, 400, languages)
        val near = recommender.similarTo(book.toItem(), pool.map { it.toItem() }, emptySet(), count)
        val byId = pool.associateBy { it.id }
        return near.mapNotNull { byId[it.id] }
    }

    companion object {
        const val DAY = 86_400_000L

        /** Turn raw events and library state into weighted signals, including derived ones. */
        fun signals(events: List<ReadingEvent>, library: List<LibraryBook>, now: Long): List<Signal> {
            val out = ArrayList<Signal>()
            for (e in events) {
                val id = e.catalogId ?: continue
                val kind = when (e.type) {
                    EventType.FINISHED -> Kind.FINISHED
                    // Listening to a book says as much about taste as reading it.
                    EventType.READ_MINUTES, EventType.LISTEN_MINUTES -> Kind.READ_TIME
                    EventType.OPENED -> Kind.STARTED
                    EventType.WANT_TO_READ -> Kind.WANT_TO_READ
                    EventType.MORE_LIKE_THIS -> Kind.MORE_LIKE_THIS
                    EventType.NOT_INTERESTED -> Kind.NOT_INTERESTED
                    else -> continue
                }
                out += Signal(id, kind, e.at, e.value)
            }
            // Abandoned: opened more than 3 weeks ago, under 10% read, not touched since.
            for (b in library) {
                val id = b.catalogId ?: continue
                val opened = b.lastOpenedAt ?: continue
                if (b.finishedAt == null && b.progression < 0.10 && now - opened > 21 * DAY) {
                    out += Signal(id, Kind.ABANDONED, opened)
                }
            }
            return out
        }
    }
}

fun CatalogBook.toItem() = Recommender.Item(id, title, author, tags, downloads)
