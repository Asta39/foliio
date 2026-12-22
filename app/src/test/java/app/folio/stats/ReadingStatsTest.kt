package app.folio.stats

import app.folio.data.user.EventType
import app.folio.data.user.Highlight
import app.folio.data.user.LibraryBook
import app.folio.data.user.ReadingEvent
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingStatsTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 22)
    private fun at(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000
    private fun book(id: Long, author: String) = LibraryBook(id = id, title = "Book $id", author = author, filePath = "/b$id.epub", coverPath = null, source = "import", catalogId = null, addedAt = 0)
    private fun read(id: Long, day: LocalDate, minutes: Double) = ReadingEvent(catalogId = null, libraryBookId = id, type = EventType.READ_MINUTES, value = minutes, at = at(day))
    private fun finished(id: Long, day: LocalDate) = ReadingEvent(catalogId = null, libraryBookId = id, type = EventType.FINISHED, at = at(day))

    @Test fun weekAndYearTotals() {
        val events = listOf(read(1, today, 30.0), read(1, today.minusDays(2), 15.0), read(2, today.minusDays(40), 60.0), read(2, LocalDate.of(2025, 6, 1), 99.0))
        val s = readingStats(events, listOf(book(1, "Jane Austen"), book(2, "Charles Dickens")), emptyList(), today, zone)
        assertEquals(7, s.lastSevenDays.size)
        assertEquals(30.0, s.lastSevenDays.last().minutes, 0.0)
        assertEquals(45.0, s.minutesLast30, 0.0)
        assertEquals(22.5, s.averageOnReadingDays!!, 0.001)
        assertEquals(105.0, s.minutesThisYear, 0.0)
        assertEquals(3, s.daysReadThisYear)
        assertEquals(listOf(2L, 1L), s.topBooks.map { it.book.id })
    }

    @Test fun authorsRankByBooksFinishedThenTime() {
        val events = listOf(finished(1, today), finished(3, today), read(2, today, 500.0))
        val library = listOf(book(1, "Jane Austen"), book(3, "Jane Austen"), book(2, "Charles Dickens"))
        val s = readingStats(events, library, emptyList(), today, zone)
        assertEquals(2, s.booksThisYear)
        assertEquals(listOf("Jane Austen", "Charles Dickens"), s.topAuthors.map { it.author })
    }

    @Test fun favouriteQuotePrefersOneWithANote() {
        fun h(id: Long, note: String?, day: LocalDate) = Highlight(id = id, bookId = 1, locatorJson = "{}", text = "It is a truth universally acknowledged.", note = note, color = 0, progression = 0.0, chapter = null, createdAt = at(day))
        val s = readingStats(emptyList(), listOf(book(1, "Jane Austen")), listOf(h(1, "love this", today.minusDays(10)), h(2, null, today)), today, zone)
        assertEquals("Book 1", s.favouriteQuote?.book?.title)
        assertNull(readingStats(emptyList(), emptyList(), emptyList(), today, zone).favouriteQuote)
    }

    @Test fun formatsMinutes() {
        assertEquals("45 min", formatMinutes(45.0))
        assertEquals("2 h", formatMinutes(120.0))
        assertEquals("2 h 15 min", formatMinutes(135.4))
    }
}
