package app.folio.recommend

import app.folio.recommend.Recommender.Item
import app.folio.recommend.Recommender.Kind
import app.folio.recommend.Recommender.Reason
import app.folio.recommend.Recommender.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommenderTest {

    private val day = 86_400_000L
    private val now = 400 * day

    private fun item(id: Int, author: String, vararg tags: String, downloads: Int = 1000) =
        Item(id, "Book $id", author, listOf("a:$author", "l:en") + tags, downloads)

    // A small catalog: romance, gothic horror, sea adventure, philosophy.
    private val austen1 = item(1, "Austen", "s:Love stories", "s:Courtship -- Fiction", "b:Romance")
    private val austen2 = item(2, "Austen", "s:Love stories", "s:Sisters -- Fiction", "b:Romance")
    private val austen3 = item(3, "Austen", "s:Love stories", "b:Romance")
    private val bronte = item(4, "Bronte", "s:Love stories", "s:Governesses -- Fiction", "b:Romance")
    private val gaskell = item(5, "Gaskell", "s:Courtship -- Fiction", "b:Romance")
    private val stoker = item(6, "Stoker", "s:Vampires -- Fiction", "b:Gothic Fiction", downloads = 90_000)
    private val shelley = item(7, "Shelley", "s:Monsters -- Fiction", "b:Gothic Fiction", downloads = 80_000)
    private val melville = item(8, "Melville", "s:Whaling -- Fiction", "b:Adventure", downloads = 70_000)
    private val plato = item(9, "Plato", "s:Political science", "b:Philosophy", downloads = 60_000)
    private val all = listOf(austen1, austen2, austen3, bronte, gaskell, stoker, shelley, melville, plato)
    private val byId = all.associateBy { it.id }
    private val popular = all.sortedByDescending { it.downloads }

    private val rec = Recommender()

    @Test
    fun finishingARomanceRanksRomanceAboveUnrelatedBooks() {
        val profile = rec.profile(listOf(Signal(1, Kind.FINISHED, now - day)), byId, now)
        val maxDl = all.maxOf { it.downloads }
        assertTrue(rec.score(profile, bronte, maxDl) > rec.score(profile, melville, maxDl))
        assertTrue(rec.score(profile, austen2, maxDl) > rec.score(profile, stoker, maxDl))
    }

    @Test
    fun forYouExcludesBooksAlreadyRead() {
        val profile = rec.profile(listOf(Signal(1, Kind.FINISHED, now)), byId, now)
        val picks = rec.forYou(profile, all, popular, count = 8, seed = 1) { byId[it]?.title }
        assertFalse(picks.any { it.item.id == 1 })
    }

    @Test
    fun forYouCapsBooksPerAuthor() {
        val profile = rec.profile(listOf(Signal(4, Kind.FINISHED, now)), byId, now)
        val picks = rec.forYou(profile, all, popular, count = 8, seed = 1) { byId[it]?.title }
        assertTrue(picks.count { it.item.author == "Austen" } <= 2)
    }

    @Test
    fun forYouKeepsPopularAndExploreBooksInTheMix() {
        val profile = rec.profile(listOf(Signal(1, Kind.FINISHED, now)), byId, now)
        val picks = rec.forYou(profile, all, popular, count = 8, seed = 7) { byId[it]?.title }
        assertTrue(picks.any { it.reason is Reason.Popular || it.reason is Reason.Explore })
        assertTrue(picks.any { it.item.id in setOf(6, 7, 8, 9) })
    }

    @Test
    fun notInterestedPushesASubjectDown() {
        val liked = rec.profile(listOf(Signal(6, Kind.FINISHED, now)), byId, now)
        val disliked = rec.profile(
            listOf(Signal(6, Kind.FINISHED, now), Signal(7, Kind.NOT_INTERESTED, now)),
            byId,
            now,
        )
        val maxDl = all.maxOf { it.downloads }
        // Shelley shares the gothic shelf; after "not interested" it is excluded and the shelf weight drops.
        assertTrue(disliked.weights.getValue("b:Gothic Fiction") < liked.weights.getValue("b:Gothic Fiction"))
        assertTrue(7 in disliked.excluded)
        assertTrue(rec.score(disliked, stoker, maxDl) >= 0.0)
    }

    @Test
    fun oldSignalsCountLessThanRecentOnes() {
        val old = rec.profile(listOf(Signal(6, Kind.FINISHED, now - 360 * day)), byId, now)
        val recent = rec.profile(listOf(Signal(6, Kind.FINISHED, now - day)), byId, now)
        assertTrue(old.weights.getValue("a:Stoker") < recent.weights.getValue("a:Stoker") / 4)
    }

    @Test
    fun coldStartFallsBackToPopular() {
        val empty = rec.profile(emptyList(), byId, now)
        assertTrue(empty.isEmpty)
        val picks = rec.forYou(empty, emptyList(), popular, count = 5, seed = 3) { null }
        assertEquals(5, picks.size)
        assertEquals(stoker.id, picks.first().item.id)
    }

    @Test
    fun sameSeedGivesTheSameShelf() {
        val profile = rec.profile(listOf(Signal(1, Kind.FINISHED, now)), byId, now)
        val a = rec.forYou(profile, all, popular, 8, seed = 42) { null }.map { it.item.id }
        val b = rec.forYou(profile, all, popular, 8, seed = 42) { null }.map { it.item.id }
        assertEquals(a, b)
    }

    @Test
    fun similarToFindsSameSubjectBooks() {
        val similar = rec.similarTo(austen1, all, exclude = emptySet(), count = 3)
        assertTrue(similar.all { "b:Romance" in it.tags })
    }

    @Test
    fun otherEditionsOfAReadBookAreNotRecommended() {
        val first = Item(20, "Frankenstein; or, The modern Prometheus", "Shelley", listOf("a:Shelley", "b:Gothic Fiction"), 100)
        val revised = Item(21, "Frankenstein; Or, The Modern Prometheus", "Shelley", listOf("a:Shelley", "b:Gothic Fiction"), 90)
        val other = Item(22, "The Last Man", "Shelley", listOf("a:Shelley", "b:Gothic Fiction"), 50)
        val items = listOf(first, revised, other, stoker)
        val profile = rec.profile(listOf(Signal(20, Kind.FINISHED, now)), items.associateBy { it.id }, now)
        val picks = rec.forYou(profile, items, items, count = 5, seed = 1) { null }.map { it.item.id }
        assertFalse(21 in picks)
        assertTrue(22 in picks)
        assertEquals(listOf(22, 6), rec.similarTo(first, items, emptySet(), 5).map { it.id })
    }

    @Test
    fun volumesOfOneWorkCountAsOneWork() {
        fun key(title: String) = Recommender.workKey(Item(1, title, "Shelley", emptyList(), 0))
        assertEquals(key("Lodore, Vol. 1 (of 3)"), key("Lodore, Vol. 2 (of 3)"))
        assertEquals(key("Lodore"), key("Lodore, Volume 3"))
        assertEquals(key("Middlemarch"), key("Middlemarch, Part 4"))
        assertFalse(key("The Last Man") == key("Lodore"))
        // "Book" only counts with a number after it.
        assertEquals("the jungle book|shelley", key("The Jungle Book"))
        assertEquals("book 2|shelley", key("Book 2")) // a title that is only a marker stays whole
    }

    @Test
    fun readTimeIsCapped() {
        val short = rec.profile(listOf(Signal(8, Kind.READ_TIME, now, value = 30.0)), byId, now)
        val huge = rec.profile(listOf(Signal(8, Kind.READ_TIME, now, value = 6000.0)), byId, now)
        assertEquals(
            2.0,
            huge.weights.getValue("a:Melville") / short.weights.getValue("a:Melville"),
            1e-9,
        )
    }
}
