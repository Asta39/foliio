package app.folio.stats

import app.folio.data.user.EventType
import app.folio.data.user.Highlight
import app.folio.data.user.LibraryBook
import app.folio.data.user.ReadingEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Everything the Reading Stats screen shows, worked out from what Folio already records. */
data class ReadingStats(
    /** Minutes read on each of the last seven days, oldest first, ending today. */
    val lastSevenDays: List<DayMinutes>,
    val minutesLast30: Double,
    /** Average over the days in the last 30 that had any reading. */
    val averageOnReadingDays: Double?,
    val year: Int,
    val minutesThisYear: Double,
    val booksThisYear: Int,
    val daysReadThisYear: Int,
    /** Books with the most reading time this year, most first. */
    val topBooks: List<BookMinutes>,
    /** Authors of the books finished (or most read) this year, most first. */
    val topAuthors: List<AuthorCount>,
    /** A passage from this year to remember: one with a note if there is one. */
    val favouriteQuote: Quote?,
) {
    val isEmpty: Boolean get() = minutesThisYear < 1 && booksThisYear == 0 && lastSevenDays.all { it.minutes < 1 }
}

data class DayMinutes(val day: LocalDate, val minutes: Double)
data class BookMinutes(val book: LibraryBook, val minutes: Double)
data class AuthorCount(val author: String, val finished: Int, val minutes: Double)
data class Quote(val text: String, val book: LibraryBook?)

fun readingStats(
    events: List<ReadingEvent>,
    library: List<LibraryBook>,
    highlights: List<Highlight>,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
): ReadingStats {
    val booksById = library.associateBy { it.id }
    fun dayOf(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    val reading = events.filter { it.type == EventType.READ_MINUTES }
    val byDay = reading.groupBy({ dayOf(it.at) }, { it.value }).mapValues { it.value.sum() }

    val week = (6L downTo 0L).map { back -> today.minusDays(back).let { DayMinutes(it, byDay[it] ?: 0.0) } }
    val month = (0L until 30L).map { byDay[today.minusDays(it)] ?: 0.0 }
    val readDays = month.filter { it >= 1.0 }

    val year = today.year
    val thisYear = reading.filter { dayOf(it.at).year == year }
    val minutesByBook = thisYear.mapNotNull { e -> e.libraryBookId?.let { it to e.value } }
        .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }

    val finished = events.asSequence()
        .filter { it.type == EventType.FINISHED && dayOf(it.at).year == year }
        .mapNotNull { it.libraryBookId }
        .distinct()
        .toList()

    // An author counts for each book of theirs finished this year, with reading time to break ties.
    val authors = (finished + minutesByBook.keys).distinct()
        .mapNotNull { booksById[it] }
        .filter { it.author.isNotBlank() }
        .groupBy { it.author.trim() }
        .map { (author, books) ->
            AuthorCount(author, books.count { it.id in finished }, books.sumOf { minutesByBook[it.id] ?: 0.0 })
        }
        .filter { it.finished > 0 || it.minutes >= 1.0 }
        .sortedWith(compareByDescending<AuthorCount> { it.finished }.thenByDescending { it.minutes })
        .take(5)

    val yearHighlights = highlights.filter { dayOf(it.createdAt).year == year && it.text.isNotBlank() }
    val favourite = (yearHighlights.filter { !it.note.isNullOrBlank() }.ifEmpty { yearHighlights })
        // Short enough to share; the most recent of those.
        .filter { it.text.length in 20..320 }
        .maxByOrNull { it.createdAt }

    return ReadingStats(
        lastSevenDays = week,
        minutesLast30 = month.sum(),
        averageOnReadingDays = readDays.takeIf { it.isNotEmpty() }?.average(),
        year = year,
        minutesThisYear = thisYear.sumOf { it.value },
        booksThisYear = finished.size,
        daysReadThisYear = thisYear.map { dayOf(it.at) }.distinct().size,
        topBooks = minutesByBook.entries.sortedByDescending { it.value }
            .mapNotNull { (id, m) -> booksById[id]?.let { BookMinutes(it, m) } }
            .filter { it.minutes >= 1.0 }
            .take(5),
        topAuthors = authors,
        favouriteQuote = favourite?.let { Quote(it.text.trim(), booksById[it.bookId]) },
    )
}

/** "2 h 15 min", "45 min", "under a minute". */
fun formatMinutes(minutes: Double): String {
    val m = minutes.toInt()
    return when {
        m < 1 -> "0 min"
        m < 60 -> "$m min"
        m % 60 == 0 -> "${m / 60} h"
        else -> "${m / 60} h ${m % 60} min"
    }
}
