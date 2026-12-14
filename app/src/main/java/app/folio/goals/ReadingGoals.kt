package app.folio.goals

import android.content.SharedPreferences
import androidx.core.content.edit
import app.folio.data.user.EventType
import app.folio.data.user.ReadingEvent
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId

/**
 * The reader's targets and switches. Small targets by default, like Apple Books: a habit first, a
 * number second. Notifications start off; people turn them on in Settings.
 */
data class GoalSettings(
    val dailyMinutes: Int = 5,
    val yearlyBooks: Int = 3,
    /** Off hides the goals card and widget content and stops goal notifications. */
    val enabled: Boolean = true,
    /** Audiobook listening counts toward the daily minutes. */
    val countListening: Boolean = true,
    /** Time with a PDF counts. On by default: PDFs in Folio are usually books someone imported. */
    val includePdfs: Boolean = true,
    /** A notification when a daily goal is met, a streak record is set or the year's goal is reached, if Folio isn't open. */
    val completionAlerts: Boolean = false,
    /** At most one evening reminder, only when there's a streak to carry on and today's goal isn't met yet. */
    val coaching: Boolean = false,
) {
    companion object {
        val MINUTE_STEPS = listOf(1, 2, 5, 10, 15, 20, 30, 45, 60, 90, 120)

        fun load(p: SharedPreferences) = GoalSettings(
            dailyMinutes = p.getInt("dailyMinutes", 5).coerceIn(1, 240),
            yearlyBooks = p.getInt("yearlyBooks", 3).coerceIn(1, 365),
            enabled = p.getBoolean("enabled", true),
            countListening = p.getBoolean("countListening", true),
            includePdfs = p.getBoolean("includePdfs", true),
            completionAlerts = p.getBoolean("completionAlerts", false),
            coaching = p.getBoolean("coaching", false),
        )
    }

    fun save(p: SharedPreferences) = p.edit {
        putInt("dailyMinutes", dailyMinutes)
        putInt("yearlyBooks", yearlyBooks)
        putBoolean("enabled", enabled)
        putBoolean("countListening", countListening)
        putBoolean("includePdfs", includePdfs)
        putBoolean("completionAlerts", completionAlerts)
        putBoolean("coaching", coaching)
    }
}

/**
 * Days that don't count against a streak: rest days the reader took, and paused stretches.
 * They don't add to a streak either; they just don't break it. [clearedAt] is "Clear Reading
 * Goals Data": goals ignore everything before it, while recommendations keep their history.
 */
data class GoalBreaks(
    val restDays: Set<LocalDate> = emptySet(),
    val pauses: List<ClosedRange<LocalDate>> = emptyList(),
    val clearedAt: Long = 0L,
) {
    fun excused(day: LocalDate) = day in restDays || pauses.any { day in it }

    /** The pause today falls in, if any. */
    fun pauseOn(day: LocalDate) = pauses.firstOrNull { day in it }

    fun restDaysInWeekOf(day: LocalDate): Int {
        val monday = day.minusDays((day.dayOfWeek.value - 1).toLong())
        return restDays.count { !it.isBefore(monday) && it.isBefore(monday.plusDays(7)) }
    }

    companion object {
        const val REST_DAYS_PER_WEEK = 2
        const val LONGEST_PAUSE_DAYS = 90

        fun load(p: SharedPreferences) = GoalBreaks(
            restDays = p.getStringSet("restDays", emptySet()).orEmpty().mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet(),
            pauses = p.getStringSet("pauses", emptySet()).orEmpty().mapNotNull { s ->
                val (from, to) = s.split("..").takeIf { it.size == 2 } ?: return@mapNotNull null
                runCatching { LocalDate.parse(from)..LocalDate.parse(to) }.getOrNull()
            },
            clearedAt = p.getLong("clearedAt", 0L),
        )
    }

    fun save(p: SharedPreferences) = p.edit {
        putStringSet("restDays", restDays.map { it.toString() }.toSet())
        putStringSet("pauses", pauses.map { "${it.start}..${it.endInclusive}" }.toSet())
        putLong("clearedAt", clearedAt)
    }
}

/** One day in the week strip under the ring. */
data class GoalDay(val date: LocalDate, val minutes: Double, val met: Boolean, val rest: Boolean = false)

data class GoalSummary(
    val today: LocalDate,
    val todayMinutes: Double,
    val dailyTarget: Int,
    /** Days in a row the target was met, counting today only once it's met. Rest days and pauses carry it over. */
    val streak: Int,
    val longestStreak: Int,
    /** The best streak before this one: beating it is a new record. */
    val previousBest: Int = 0,
    /** Monday to Sunday of this week. */
    val week: List<GoalDay>,
    val booksThisYear: Int,
    val yearlyTarget: Int,
    val restToday: Boolean = false,
    /** The last day of the pause today is in. */
    val pausedUntil: LocalDate? = null,
    val restDaysLeftThisWeek: Int = GoalBreaks.REST_DAYS_PER_WEEK,
) {
    val todayProgress: Float get() = (todayMinutes / dailyTarget).toFloat().coerceIn(0f, 1f)
    val todayMet: Boolean get() = todayMinutes >= dailyTarget

    /** Today's goal met with a streak longer than any before. Only once a run passes an earlier one of 3 days or more. */
    val newRecord: Boolean get() = todayMet && previousBest >= 3 && streak == previousBest + 1

    val canRestToday: Boolean get() = !todayMet && !restToday && pausedUntil == null && restDaysLeftThisWeek > 0
}

/** Which reading counts toward goals, after the reader's switches. */
internal fun countsTowardGoals(event: ReadingEvent, settings: GoalSettings, pdfBookIds: Set<Long>): Boolean = when (event.type) {
    EventType.READ_MINUTES -> settings.includePdfs || event.libraryBookId !in pdfBookIds
    EventType.LISTEN_MINUTES -> settings.countListening
    else -> false
}

/**
 * Builds the goals from the reading events Folio already keeps for recommendations: reading and
 * listening time (one event per sitting, at its end) and finished books. A sitting counts toward
 * the day it ended. [liveMinutes] is time in the book on screen now, not saved yet.
 */
fun goalSummary(
    events: List<ReadingEvent>,
    settings: GoalSettings,
    today: LocalDate,
    breaks: GoalBreaks = GoalBreaks(),
    pdfBookIds: Set<Long> = emptySet(),
    liveMinutes: Double = 0.0,
    zone: ZoneId = ZoneId.systemDefault(),
): GoalSummary {
    fun dayOf(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val counted = events.filter { it.at >= breaks.clearedAt }

    val minutesByDay = minutesByDay(counted, settings, pdfBookIds, zone).toMutableMap()
    if (liveMinutes > 0) minutesByDay[today] = (minutesByDay[today] ?: 0.0) + liveMinutes
    val target = settings.dailyMinutes.toDouble()
    fun met(day: LocalDate) = (minutesByDay[day] ?: 0.0) >= target

    // A streak isn't broken until the day is over: before today's goal is met, count from yesterday.
    // Rest days and pauses are stepped over without adding to it.
    var streak = 0
    var day = today
    if (!met(today)) day = today.minusDays(1)
    val earliest = minutesByDay.keys.minOrNull() ?: today
    while (!day.isBefore(earliest)) {
        if (met(day)) streak++ else if (!breaks.excused(day)) break
        day = day.minusDays(1)
    }

    // Walk every day up to yesterday: finished runs give the record to beat.
    var bestFinished = 0
    var run = 0
    var d = earliest
    while (d.isBefore(today)) {
        when {
            met(d) -> run++
            breaks.excused(d) -> Unit
            else -> { bestFinished = maxOf(bestFinished, run); run = 0 }
        }
        d = d.plusDays(1)
    }

    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val week = (0L until 7L).map { i ->
        val date = monday.plusDays(i)
        GoalDay(date, minutesByDay[date] ?: 0.0, met(date), rest = breaks.excused(date) && !date.isAfter(today))
    }

    return GoalSummary(
        today = today,
        todayMinutes = minutesByDay[today] ?: 0.0,
        dailyTarget = settings.dailyMinutes,
        streak = streak,
        longestStreak = maxOf(bestFinished, streak),
        previousBest = bestFinished,
        week = week,
        booksThisYear = finishedIn(counted, zone) { it.year == today.year }.size,
        yearlyTarget = settings.yearlyBooks,
        restToday = today in breaks.restDays,
        pausedUntil = breaks.pauseOn(today)?.endInclusive,
        restDaysLeftThisWeek = (GoalBreaks.REST_DAYS_PER_WEEK - breaks.restDaysInWeekOf(today)).coerceAtLeast(0),
    )
}

internal fun minutesByDay(events: List<ReadingEvent>, settings: GoalSettings, pdfBookIds: Set<Long>, zone: ZoneId): Map<LocalDate, Double> =
    events.asSequence()
        .filter { countsTowardGoals(it, settings, pdfBookIds) }
        .groupBy({ Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }, { it.value })
        .mapValues { it.value.sum() }

/** A finished book, by the library book when there is one, else by its catalog number. */
data class FinishedBook(val libraryBookId: Long?, val catalogId: Int?, val at: Long)

/** Books finished on days matching [inRange], each once (a re-read counts once), oldest first. */
internal fun finishedIn(events: List<ReadingEvent>, zone: ZoneId, inRange: (LocalDate) -> Boolean): List<FinishedBook> =
    events.asSequence()
        .filter { it.type == EventType.FINISHED && inRange(Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate()) }
        .distinctBy { it.libraryBookId?.let { id -> "lib$id" } ?: it.catalogId?.let { id -> "cat$id" } ?: "event${it.id}" }
        .map { FinishedBook(it.libraryBookId, it.catalogId, it.at) }
        .toList()

/** "Your Week in Reading": last week, Monday to Sunday, next to the reader's usual week. */
data class WeekInReading(
    val start: LocalDate,
    val minutes: Double,
    val daysRead: Int,
    val booksFinished: Int,
    /** The average of the four weeks before, when there was reading in them. */
    val usualMinutes: Double?,
) {
    val hasReading: Boolean get() = minutes >= 1 || booksFinished > 0
}

fun weekInReading(
    events: List<ReadingEvent>,
    settings: GoalSettings,
    weekStart: LocalDate,
    breaks: GoalBreaks = GoalBreaks(),
    pdfBookIds: Set<Long> = emptySet(),
    zone: ZoneId = ZoneId.systemDefault(),
): WeekInReading {
    val counted = events.filter { it.at >= breaks.clearedAt }
    val byDay = minutesByDay(counted, settings, pdfBookIds, zone)
    fun minutesIn(from: LocalDate) = (0L until 7L).sumOf { byDay[from.plusDays(it)] ?: 0.0 }
    val before = (1L..4L).map { minutesIn(weekStart.minusWeeks(it)) }
    val end = weekStart.plusDays(7)
    return WeekInReading(
        start = weekStart,
        minutes = minutesIn(weekStart),
        daysRead = (0L until 7L).count { (byDay[weekStart.plusDays(it)] ?: 0.0) >= 1.0 },
        booksFinished = finishedIn(counted, zone) { !it.isBefore(weekStart) && it.isBefore(end) }.size,
        usualMinutes = before.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average(),
    )
}

/** "Your Year in Reading", for the Home card in December and the first week of January. */
data class YearInReading(
    val year: Int,
    val minutes: Double,
    val daysRead: Int,
    val books: List<FinishedBook>,
    val longestStreak: Int,
    /** The month with the most reading time. */
    val topMonth: Month?,
) {
    val hasReading: Boolean get() = minutes >= 1 || books.isNotEmpty()
}

fun yearInReading(
    events: List<ReadingEvent>,
    settings: GoalSettings,
    year: Int,
    breaks: GoalBreaks = GoalBreaks(),
    pdfBookIds: Set<Long> = emptySet(),
    zone: ZoneId = ZoneId.systemDefault(),
): YearInReading {
    val counted = events.filter { it.at >= breaks.clearedAt }
    val byDay = minutesByDay(counted, settings, pdfBookIds, zone).filterKeys { it.year == year }
    val target = settings.dailyMinutes.toDouble()
    var longest = 0
    var run = 0
    var d = LocalDate.of(year, 1, 1)
    while (d.year == year) {
        when {
            (byDay[d] ?: 0.0) >= target -> { run++; longest = maxOf(longest, run) }
            breaks.excused(d) -> Unit
            else -> run = 0
        }
        d = d.plusDays(1)
    }
    return YearInReading(
        year = year,
        minutes = byDay.values.sum(),
        daysRead = byDay.values.count { it >= 1.0 },
        books = finishedIn(counted, zone) { it.year == year },
        longestStreak = longest,
        // Only worth saying once there's more than one month to compare.
        topMonth = byDay.entries.groupBy({ it.key.month }, { it.value }).mapValues { it.value.sum() }
            .filterValues { it >= 1.0 }.takeIf { it.size >= 2 }?.maxByOrNull { it.value }?.key,
    )
}

/** Which look-back Home offers today, if any: the year through December and into the first week of January, else last week on Mondays. */
sealed interface LookBack {
    data class Year(val year: Int) : LookBack
    data class Week(val start: LocalDate) : LookBack

    /** Stable for "don't show this one again". */
    val id: String get() = when (this) {
        is Year -> "year-$year"
        is Week -> "week-$start"
    }

    companion object {
        fun forToday(today: LocalDate): List<LookBack> = buildList {
            when {
                today.month == Month.DECEMBER -> add(Year(today.year))
                today.month == Month.JANUARY && today.dayOfMonth <= 7 -> add(Year(today.year - 1))
            }
            if (today.dayOfWeek == java.time.DayOfWeek.MONDAY) add(Week(today.minusWeeks(1)))
        }
    }
}
