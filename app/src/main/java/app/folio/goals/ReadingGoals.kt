package app.folio.goals

import android.content.SharedPreferences
import androidx.core.content.edit
import app.folio.data.user.EventType
import app.folio.data.user.ReadingEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The reader's own targets. Small by default, like Apple Books: a habit first, a number second. */
data class GoalSettings(val dailyMinutes: Int = 5, val yearlyBooks: Int = 3) {
    companion object {
        val MINUTE_STEPS = listOf(1, 2, 5, 10, 15, 20, 30, 45, 60, 90, 120)

        fun load(p: SharedPreferences) = GoalSettings(
            dailyMinutes = p.getInt("dailyMinutes", 5).coerceIn(1, 240),
            yearlyBooks = p.getInt("yearlyBooks", 3).coerceIn(1, 365),
        )
    }

    fun save(p: SharedPreferences) = p.edit {
        putInt("dailyMinutes", dailyMinutes)
        putInt("yearlyBooks", yearlyBooks)
    }
}

/** One day in the week strip under the ring. */
data class GoalDay(val date: LocalDate, val minutes: Double, val met: Boolean)

data class GoalSummary(
    val todayMinutes: Double,
    val dailyTarget: Int,
    /** Days in a row the target was met, counting today only once it's met. */
    val streak: Int,
    val longestStreak: Int,
    /** Monday to Sunday of this week. */
    val week: List<GoalDay>,
    val booksThisYear: Int,
    val yearlyTarget: Int,
) {
    val todayProgress: Float get() = (todayMinutes / dailyTarget).toFloat().coerceIn(0f, 1f)
    val todayMet: Boolean get() = todayMinutes >= dailyTarget
}

/**
 * Builds the goals from the reading events Folio already keeps for recommendations: reading time
 * (one event per sitting, at its end) and finished books. A sitting counts toward the day it ended.
 */
fun goalSummary(
    events: List<ReadingEvent>,
    settings: GoalSettings,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
): GoalSummary {
    fun dayOf(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    val minutesByDay = events.asSequence()
        .filter { it.type == EventType.READ_MINUTES }
        .groupBy({ dayOf(it.at) }, { it.value })
        .mapValues { it.value.sum() }
    val target = settings.dailyMinutes.toDouble()
    fun met(day: LocalDate) = (minutesByDay[day] ?: 0.0) >= target

    // A streak isn't broken until the day is over: before today's goal is met, count from yesterday.
    var streak = 0
    var day = if (met(today)) today else today.minusDays(1)
    while (met(day)) { streak++; day = day.minusDays(1) }

    var longest = 0
    var run = 0
    var previous: LocalDate? = null
    for (d in minutesByDay.keys.filter(::met).sorted()) {
        run = if (previous != null && d == previous.plusDays(1)) run + 1 else 1
        longest = maxOf(longest, run)
        previous = d
    }

    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val week = (0L until 7L).map { i ->
        val d = monday.plusDays(i)
        GoalDay(d, minutesByDay[d] ?: 0.0, met(d))
    }

    // A book finished twice (a re-read) counts once a year.
    val books = events.asSequence()
        .filter { it.type == EventType.FINISHED && dayOf(it.at).year == today.year }
        .map { it.libraryBookId?.let { id -> "lib$id" } ?: it.catalogId?.let { id -> "cat$id" } ?: "event${it.id}" }
        .distinct()
        .count()

    return GoalSummary(
        todayMinutes = minutesByDay[today] ?: 0.0,
        dailyTarget = settings.dailyMinutes,
        streak = streak,
        longestStreak = maxOf(longest, streak),
        week = week,
        booksThisYear = books,
        yearlyTarget = settings.yearlyBooks,
    )
}
