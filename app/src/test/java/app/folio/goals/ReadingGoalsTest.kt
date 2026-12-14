package app.folio.goals

import app.folio.data.user.EventType
import app.folio.data.user.ReadingEvent
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingGoalsTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 14) // a Monday

    private fun read(day: LocalDate, minutes: Double, hour: Int = 20) = ReadingEvent(
        catalogId = 84, libraryBookId = 1, type = EventType.READ_MINUTES, value = minutes,
        at = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli(),
    )

    private fun finished(day: LocalDate, book: Long) = ReadingEvent(
        catalogId = null, libraryBookId = book, type = EventType.FINISHED,
        at = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
    )

    private fun summary(vararg events: ReadingEvent, settings: GoalSettings = GoalSettings(dailyMinutes = 10)) =
        goalSummary(events.toList(), settings, today, zone = zone)

    @Test fun sittingsOnTheSameDayAddUp() {
        val s = summary(read(today, 4.0, 8), read(today, 7.5, 21))
        assertEquals(11.5, s.todayMinutes, 0.001)
        assertTrue(s.todayMet)
        assertEquals(1f, s.todayProgress)
    }

    @Test fun streakCountsBackFromTodayWhenTodayIsMet() {
        val s = summary(read(today, 12.0), read(today.minusDays(1), 10.0), read(today.minusDays(2), 30.0), read(today.minusDays(4), 15.0))
        assertEquals(3, s.streak)
    }

    @Test fun streakIsNotBrokenBeforeTheDayEnds() {
        val s = summary(read(today, 3.0), read(today.minusDays(1), 10.0), read(today.minusDays(2), 10.0))
        assertFalse(s.todayMet)
        assertEquals(2, s.streak)
    }

    @Test fun aMissedDayEndsTheStreak() {
        val s = summary(read(today.minusDays(2), 20.0), read(today.minusDays(3), 20.0))
        assertEquals(0, s.streak)
        assertEquals(2, s.longestStreak)
    }

    @Test fun daysUnderTheTargetDontCount() {
        val s = summary(read(today, 9.9), read(today.minusDays(1), 9.0))
        assertEquals(0, s.streak)
        assertEquals(0, s.longestStreak)
    }

    @Test fun weekRunsMondayToSunday() {
        val wednesday = LocalDate.of(2026, 12, 16)
        val s = goalSummary(listOf(read(LocalDate.of(2026, 12, 14), 10.0)), GoalSettings(dailyMinutes = 10), wednesday, zone = zone)
        assertEquals(7, s.week.size)
        assertEquals(LocalDate.of(2026, 12, 14), s.week.first().date)
        assertEquals(LocalDate.of(2026, 12, 20), s.week.last().date)
        assertTrue(s.week.first().met)
        assertFalse(s.week[1].met)
    }

    @Test fun booksCountOncePerYearAndOnlyThisYear() {
        val s = summary(
            finished(today.minusDays(10), 1), finished(today.minusDays(3), 1), // re-read
            finished(today.minusDays(1), 2),
            finished(LocalDate.of(2025, 12, 31), 3),
        )
        assertEquals(2, s.booksThisYear)
    }

    @Test fun aSittingCountsTowardTheDayItEnded() {
        val justAfterMidnight = ReadingEvent(catalogId = null, libraryBookId = 1, type = EventType.READ_MINUTES, value = 40.0,
            at = today.atTime(0, 10).atZone(zone).toInstant().toEpochMilli())
        val s = summary(justAfterMidnight)
        assertEquals(40.0, s.todayMinutes, 0.001)
    }
}
