package app.folio.recommend

import app.folio.data.catalog.CatalogStore
import app.folio.data.user.EventType
import app.folio.data.user.LibraryBook
import app.folio.data.user.ReadingEvent
import app.folio.recommend.Recommender.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedSignalsTest {
    private val day = HomeFeed.DAY
    private val now = 1_000 * day

    private fun book(catalogId: Int?, opened: Long?, progression: Double, finished: Long? = null) = LibraryBook(
        id = catalogId?.toLong() ?: 99,
        title = "t",
        author = "a",
        filePath = "/f",
        coverPath = null,
        source = "gutenberg",
        catalogId = catalogId,
        addedAt = 0,
        lastOpenedAt = opened,
        progression = progression,
        finishedAt = finished,
    )

    @Test
    fun eventsMapToSignalKinds() {
        val events = listOf(
            ReadingEvent(catalogId = 1, libraryBookId = 1, type = EventType.FINISHED, at = now),
            ReadingEvent(catalogId = 2, libraryBookId = null, type = EventType.NOT_INTERESTED, at = now),
            ReadingEvent(catalogId = 3, libraryBookId = 3, type = EventType.READ_MINUTES, value = 45.0, at = now),
            ReadingEvent(catalogId = null, libraryBookId = 4, type = EventType.FINISHED, at = now), // imported book: no catalog id
        )
        val signals = HomeFeed.signals(events, emptyList(), now)
        assertEquals(listOf(Kind.FINISHED, Kind.NOT_INTERESTED, Kind.READ_TIME), signals.map { it.kind })
        assertEquals(45.0, signals[2].value, 0.0)
    }

    @Test
    fun staleBarelyStartedBooksCountAsAbandoned() {
        val library = listOf(
            book(10, opened = now - 30 * day, progression = 0.04), // abandoned
            book(11, opened = now - 30 * day, progression = 0.40), // got well into it
            book(12, opened = now - 2 * day, progression = 0.02), // just started
            book(13, opened = now - 30 * day, progression = 0.01, finished = now - 29 * day), // finished
            book(14, opened = null, progression = 0.0), // never opened
        )
        val abandoned = HomeFeed.signals(emptyList(), library, now).filter { it.kind == Kind.ABANDONED }.map { it.itemId }
        assertEquals(listOf(10), abandoned)
    }

    @Test
    fun authorNamesAreShownFirstNameFirst() {
        assertEquals("Jane Austen", CatalogStore.displayAuthor("Austen, Jane, 1775-1817"))
        assertEquals("Mary Wollstonecraft Shelley", CatalogStore.displayAuthor("Shelley, Mary Wollstonecraft, 1797-1851 [Editor]"))
        assertEquals("Homer", CatalogStore.displayAuthor("Homer, 751? BCE-651? BCE"))
        assertTrue(CatalogStore.displayAuthor("Marx, Karl, 1818-1883|Engels, Friedrich, 1820-1895") == "Karl Marx, Friedrich Engels")
        assertEquals("", CatalogStore.displayAuthor(null))
        // Spelled-out names in brackets are dropped.
        assertEquals("F. Scott Fitzgerald", CatalogStore.displayAuthor("Fitzgerald, F. Scott (Francis Scott), 1896-1940"))
        assertEquals("W. E. B. Du Bois", CatalogStore.displayAuthor("Du Bois, W. E. B. (William Edward Burghardt), 1868-1963"))
        assertEquals("E. Nesbit", CatalogStore.displayAuthor("Nesbit, E. (Edith), 1858-1924"))
        // Titles after the first name are left off; by-names stay after the name.
        assertEquals("Leo Tolstoy", CatalogStore.displayAuthor("Tolstoy, Leo, graf, 1828-1910"))
        assertEquals("Augustine of Hippo", CatalogStore.displayAuthor("Augustine, of Hippo, Saint, 354-430"))
        assertEquals("Plato", CatalogStore.displayAuthor("Plato, 428? BCE-348? BCE"))
    }
}
