package app.folio.goals

import app.folio.data.user.EventType
import app.folio.data.user.ReadingEvent
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rest days, pauses, records, what counts, and the look-backs. */
class GoalBreaksTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 14) // a Monday
    private val settings = GoalSettings(dailyMinutes = 10)

    private fun at(day: LocalDate, hour: Int = 20) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun read(day: LocalDate, minutes: Double = 15.0, book: Long = 1) =
        ReadingEvent(catalogId = 84, libraryBookId = book, type = EventType.READ_MINUTES, value = minutes, at = at(day))
    private fun listen(day: LocalDate, minutes: Double = 15.0) =
        ReadingEvent(catalogId = 84, libraryBookId = null, type = EventType.LISTEN_MINUTES, value = minutes, at = at(day))
    private fun finished(day: LocalDate, book: Long) =
        ReadingEvent(catalogId = null, libraryBookId = book, type = EventType.FINISHED, at = at(day, 12))
    private fun daysBack(vararg n: Long) = n.map { read(today.minusDays(it)) }

    private fun summary(events: List<ReadingEvent>, breaks: GoalBreaks = GoalBreaks(), s: GoalSettings = settings, pdfs: Set<Long> = emptySet(), live: Double = 0.0) =
        goalSummary(events, s, today, breaks, pdfs, live, zone)

    @Test fun aRestDayCarriesTheStreakWithoutAddingToIt() {
        // Read the 3 days before yesterday, rested yesterday, read today.
        val events = daysBack(0, 2, 3, 4)
        assertEquals(1, summary(events).streak)
        assertEquals(4, summary(events, GoalBreaks(restDays = setOf(today.minusDays(1)))).streak)
    }

    @Test fun aPauseCarriesTheStreakAcrossManyDays() {
        val events = daysBack(0, 20, 21)
        val pause = GoalBreaks(pauses = listOf(today.minusDays(19)..today.minusDays(1)))
        assertEquals(3, summary(events, pause).streak)
        assertEquals(today.plusDays(3), summary(events, GoalBreaks(pauses = listOf(today..today.plusDays(3)))).pausedUntil)
    }

    @Test fun restingTodayKeepsYesterdaysStreakShowing() {
        val s = summary(daysBack(1, 2), GoalBreaks(restDays = setOf(today)))
        assertEquals(2, s.streak)
        assertTrue(s.restToday)
        assertFalse(s.canRestToday)
        assertTrue(s.week.first { it.date == today }.rest)
    }

    @Test fun twoRestDaysAWeek() {
        val sunday = today.minusDays(1) // last week's: doesn't count against this week
        assertTrue(summary(emptyList(), GoalBreaks(restDays = setOf(sunday))).canRestToday)
        val full = summary(emptyList(), GoalBreaks(restDays = setOf(today.plusDays(1), today.plusDays(2))))
        assertEquals(0, full.restDaysLeftThisWeek)
        assertFalse(full.canRestToday)
    }

    @Test fun noRestDayOnceTodaysGoalIsMet() {
        assertFalse(summary(daysBack(0)).canRestToday)
    }

    @Test fun aNewRecordIsMarkedOnceOnTheDayItPassesTheOldOne() {
        // An old 3-day run, a gap, then 3 days up to yesterday: today makes 4.
        val old = daysBack(20, 21, 22)
        val run = daysBack(1, 2, 3)
        val s = summary(old + run + read(today))
        assertEquals(3, s.previousBest)
        assertEquals(4, s.streak)
        assertTrue(s.newRecord)
        // Tomorrow's 5 extends the record but isn't a new moment.
        val tomorrow = goalSummary(old + run + read(today) + read(today.plusDays(1)), settings, today.plusDays(1), zone = zone)
        assertEquals(5, tomorrow.streak)
        assertFalse(tomorrow.newRecord)
        assertEquals(5, tomorrow.longestStreak)
    }

    @Test fun aFirstStreakIsNeverARecordMoment() {
        val s = summary(daysBack(0, 1, 2, 3, 4))
        assertEquals(0, s.previousBest)
        assertFalse(s.newRecord)
        assertEquals(5, s.longestStreak)
    }

    @Test fun listeningCountsUnlessSwitchedOff() {
        val events = listOf(listen(today, 12.0))
        assertTrue(summary(events).todayMet)
        assertFalse(summary(events, s = settings.copy(countListening = false)).todayMet)
    }

    @Test fun pdfTimeCountsUnlessSwitchedOff() {
        val events = listOf(read(today, 12.0, book = 7))
        assertTrue(summary(events, pdfs = setOf(7)).todayMet)
        assertFalse(summary(events, s = settings.copy(includePdfs = false), pdfs = setOf(7)).todayMet)
        assertTrue(summary(events, s = settings.copy(includePdfs = false), pdfs = setOf(8)).todayMet)
    }

    @Test fun liveMinutesMoveTheRingBeforeTheyAreSaved() {
        val s = summary(listOf(read(today, 6.0)), live = 4.5)
        assertEquals(10.5, s.todayMinutes, 0.001)
        assertTrue(s.todayMet)
    }

    @Test fun clearingStartsGoalsAfresh() {
        val events = daysBack(1, 2, 3) + finished(today.minusDays(2), 5)
        val s = summary(events, GoalBreaks(clearedAt = at(today, 0)))
        assertEquals(0, s.streak)
        assertEquals(0, s.longestStreak)
        assertEquals(0, s.booksThisYear)
    }

    @Test fun breaksSurviveSavingAndLoading() {
        val prefs = FakePrefs()
        val b = GoalBreaks(setOf(today), listOf(today.minusDays(9)..today.minusDays(2)), 1234L)
        b.save(prefs)
        assertEquals(b, GoalBreaks.load(prefs))
    }

    @Test fun lastWeekNextToTheUsualWeek() {
        val lastMonday = today.minusWeeks(1)
        val events = listOf(read(lastMonday, 30.0), read(lastMonday.plusDays(2), 20.0), finished(lastMonday.plusDays(3), 4)) +
            (1L..4L).map { read(lastMonday.minusWeeks(it), 20.0) }
        val w = weekInReading(events, settings, lastMonday, zone = zone)
        assertEquals(50.0, w.minutes, 0.001)
        assertEquals(2, w.daysRead)
        assertEquals(1, w.booksFinished)
        assertEquals(20.0, w.usualMinutes!!, 0.001)
        assertNull(weekInReading(events.take(3), settings, lastMonday, zone = zone).usualMinutes)
    }

    @Test fun theYearInReading() {
        val events = listOf(
            read(LocalDate.of(2026, 3, 1), 40.0), read(LocalDate.of(2026, 3, 2), 40.0), read(LocalDate.of(2026, 3, 3), 40.0),
            read(LocalDate.of(2026, 7, 9), 30.0), read(LocalDate.of(2025, 12, 31), 99.0),
            finished(LocalDate.of(2026, 3, 3), 1), finished(LocalDate.of(2026, 8, 1), 2), finished(LocalDate.of(2026, 9, 1), 2),
        )
        val y = yearInReading(events, settings, 2026, zone = zone)
        assertEquals(150.0, y.minutes, 0.001)
        assertEquals(4, y.daysRead)
        assertEquals(2, y.books.size) // a re-read counts once
        assertEquals(3, y.longestStreak)
        assertEquals(Month.MARCH, y.topMonth)
        // One month of reading has no "most".
        assertNull(yearInReading(events.take(3), settings, 2026, zone = zone).topMonth)
    }

    @Test fun whichLookBackIsDue() {
        assertEquals(listOf(LookBack.Year(2026), LookBack.Week(LocalDate.of(2026, 12, 7))), LookBack.forToday(today))
        assertEquals(listOf(LookBack.Year(2026)), LookBack.forToday(today.plusDays(1)))
        assertEquals(listOf(LookBack.Year(2026)), LookBack.forToday(LocalDate.of(2027, 1, 6)))
        assertEquals(emptyList<LookBack>(), LookBack.forToday(LocalDate.of(2027, 1, 8))) // a Friday
        assertEquals(listOf(LookBack.Week(LocalDate.of(2027, 3, 1))), LookBack.forToday(LocalDate.of(2027, 3, 8)))
    }

    @Test fun coachingOnlyWhenThereIsAStreakToCarryOn() {
        assertTrue(CoachingWorker.shouldRemind(summary(daysBack(1, 2))))
        assertFalse(CoachingWorker.shouldRemind(summary(emptyList()))) // nothing to carry on
        assertFalse(CoachingWorker.shouldRemind(summary(daysBack(0, 1)))) // already met
        assertFalse(CoachingWorker.shouldRemind(summary(daysBack(1), GoalBreaks(restDays = setOf(today)))))
        assertFalse(CoachingWorker.shouldRemind(summary(daysBack(1), GoalBreaks(pauses = listOf(today..today.plusDays(6))))))
    }
}

/** Enough of SharedPreferences for load and save. */
private class FakePrefs : android.content.SharedPreferences {
    private val map = mutableMapOf<String, Any?>()
    override fun getAll(): MutableMap<String, *> = map
    override fun getString(key: String, defValue: String?) = map[key] as String? ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = map[key] as MutableSet<String>? ?: defValues
    override fun getInt(key: String, defValue: Int) = map[key] as Int? ?: defValue
    override fun getLong(key: String, defValue: Long) = map[key] as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float) = map[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = map[key] as Boolean? ?: defValue
    override fun contains(key: String) = key in map
    override fun registerOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
        override fun putString(key: String, value: String?) = apply { map[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { map[key] = values }
        override fun putInt(key: String, value: Int) = apply { map[key] = value }
        override fun putLong(key: String, value: Long) = apply { map[key] = value }
        override fun putFloat(key: String, value: Float) = apply { map[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
        override fun remove(key: String) = apply { map.remove(key) }
        override fun clear() = apply { map.clear() }
        override fun commit() = true
        override fun apply() = Unit
    }
}
