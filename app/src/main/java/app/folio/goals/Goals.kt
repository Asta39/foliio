package app.folio.goals

import android.app.Application
import androidx.core.content.edit
import app.folio.data.user.LibraryBook
import app.folio.data.user.ReadingEvent
import app.folio.data.user.UserDatabase
import app.folio.widget.GoalsWidget
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.floor

/** A moment worth a quiet word: shown in the reader, or as a notification when Folio isn't open. */
sealed interface GoalMoment {
    data class DailyGoal(val target: Int, val streak: Int, val record: Boolean) : GoalMoment
    data class YearGoal(val books: Int, val year: Int) : GoalMoment
}

/**
 * Reading goals for the whole app: targets and switches, rest days and pauses, the live count
 * while a book is open or playing, and the moments worth marking. Home, the reader, the widget,
 * Settings and the evening reminder all read from here, so they always agree.
 */
@OptIn(FlowPreview::class)
class Goals(
    private val app: Application,
    db: UserDatabase,
    private val scope: CoroutineScope,
    /** Whether a Folio screen is showing; notifications are only for when it isn't. */
    private val isForeground: () -> Boolean,
) {
    /** Targets and switches: Reset Preferences clears these. */
    private val prefs = app.getSharedPreferences("goals", Application.MODE_PRIVATE)
    /** Rest days, pauses and what was already celebrated: history, so Reset Preferences leaves it. */
    private val days = app.getSharedPreferences("goal_days", Application.MODE_PRIVATE)

    private val _settings = MutableStateFlow(GoalSettings.load(prefs))
    val settings: StateFlow<GoalSettings> = _settings.asStateFlow()

    private val _breaks = MutableStateFlow(GoalBreaks.load(days))
    val breaks: StateFlow<GoalBreaks> = _breaks.asStateFlow()

    private data class Live(val reading: Double = 0.0, val readingPdf: Boolean = false, val listening: Double = 0.0)
    private val live = MutableStateFlow(Live())

    private val _today = MutableStateFlow(LocalDate.now())
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    /** Null until the database has answered, so a first empty list never looks like a change. */
    val events: StateFlow<List<ReadingEvent>?> = db.events().observeAll().stateIn(scope, SharingStarted.Eagerly, null)
    val pdfBookIds: StateFlow<Set<Long>?> = db.library().observeRecent()
        .map { books -> books.filter { it.isPdf }.map { it.id }.toSet() }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, null)

    val summary: StateFlow<GoalSummary?> = combine(
        events.filterNotNull(),
        _settings,
        _breaks,
        pdfBookIds.filterNotNull(),
        combine(live, _today) { l, d -> l to d },
    ) { events, settings, breaks, pdfs, (l, day) ->
        val liveMinutes = (if (settings.includePdfs || !l.readingPdf) l.reading else 0.0) +
            (if (settings.countListening) l.listening else 0.0)
        goalSummary(events, settings, day, breaks, pdfs, liveMinutes)
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    private val _moments = MutableSharedFlow<GoalMoment>(extraBufferCapacity = 4)
    val moments: SharedFlow<GoalMoment> = _moments.asSharedFlow()

    private val _finished = MutableStateFlow<LibraryBook?>(null)
    /** A book just finished, for the "You finished" sheet. */
    val finished: StateFlow<LibraryBook?> = _finished.asStateFlow()

    private val _seenLookBacks = MutableStateFlow(days.getStringSet("seenLookBacks", emptySet()).orEmpty())
    val seenLookBacks: StateFlow<Set<String>> = _seenLookBacks.asStateFlow()

    init {
        // The date, so the ring and streak roll over at midnight with Folio open.
        scope.launch {
            while (true) {
                delay(30_000)
                LocalDate.now().let { if (it != _today.value) _today.value = it }
            }
        }
        scope.launch { watchForMoments() }
        // The widget follows what it shows, not every live tick.
        scope.launch {
            combine(summary.filterNotNull(), _settings) { s, settings ->
                listOf(settings.enabled, floor(s.todayMinutes).toInt(), s.dailyTarget, s.streak, s.week.map { it.met to it.rest }, s.today, s.pausedUntil)
            }.distinctUntilChanged().debounce(1_000).collect { GoalsWidget.refresh(app) }
        }
    }

    private suspend fun watchForMoments() {
        var previous: GoalSummary? = null
        summary.filterNotNull().collect { s ->
            val p = previous
            previous = s
            val settings = _settings.value
            if (p == null || p.today != s.today || !settings.enabled) return@collect
            if (!p.todayMet && s.todayMet && days.getString("dailyCelebrated", null) != s.today.toString()) {
                days.edit { putString("dailyCelebrated", s.today.toString()) }
                announce(GoalMoment.DailyGoal(s.dailyTarget, s.streak, s.newRecord), settings)
            }
            if (p.booksThisYear < s.yearlyTarget && s.booksThisYear >= s.yearlyTarget && days.getInt("yearCelebrated", 0) != s.today.year) {
                days.edit { putInt("yearCelebrated", s.today.year) }
                announce(GoalMoment.YearGoal(s.booksThisYear, s.today.year), settings)
            }
        }
    }

    private fun announce(moment: GoalMoment, settings: GoalSettings) {
        _moments.tryEmit(moment)
        if (!isForeground() && settings.completionAlerts) GoalNotifications.completion(app, moment)
    }

    fun setSettings(next: GoalSettings) {
        val old = _settings.value
        next.save(prefs)
        _settings.value = next
        if (old.coaching != next.coaching || old.enabled != next.enabled) {
            CoachingWorker.schedule(app, on = next.enabled && next.coaching)
        }
    }

    /** Reset Preferences: targets and switches back to their defaults. History stays. */
    fun resetSettings() {
        prefs.edit { clear() }
        setSettings(GoalSettings())
    }

    /** Settings → Clear Reading Goals Data: time, streaks, rest days and the year's books start again. */
    fun clearData() {
        days.edit { clear() }
        _seenLookBacks.value = emptySet()
        setBreaks(GoalBreaks(clearedAt = System.currentTimeMillis()))
    }

    fun takeRestDay() {
        if (summary.value?.canRestToday != true) return
        setBreaks(_breaks.value.let { it.copy(restDays = it.restDays + _today.value) })
    }

    fun undoRestDay() = setBreaks(_breaks.value.let { it.copy(restDays = it.restDays - _today.value) })

    /** Pauses goals from today for [length] days (at most 90): streaks wait, unmet days don't count. */
    fun pause(length: Int) {
        val today = _today.value
        val until = today.plusDays((length.coerceIn(1, GoalBreaks.LONGEST_PAUSE_DAYS) - 1).toLong())
        setBreaks(_breaks.value.let { b -> b.copy(pauses = b.pauses.filterNot { today in it } + (today..until)) })
    }

    /** Ends the pause now. Days already paused stay paused, so the streak is kept. */
    fun resume() {
        val today = _today.value
        val b = _breaks.value
        val current = b.pauseOn(today) ?: return
        val kept = if (current.start < today) listOf(current.start..today.minusDays(1)) else emptyList()
        setBreaks(b.copy(pauses = b.pauses.filterNot { it == current } + kept))
    }

    private fun setBreaks(next: GoalBreaks) {
        next.save(days)
        _breaks.value = next
    }

    /** Time in the book on screen that isn't saved yet, so the ring moves while reading. */
    fun setLiveReading(minutes: Double, pdf: Boolean) = live.update { it.copy(reading = minutes, readingPdf = pdf) }

    fun setLiveListening(minutes: Double) = live.update { it.copy(listening = minutes) }

    /** Called when a book is finished for the first time. The sheet shows once the reader closes. */
    fun celebrate(book: LibraryBook) {
        if (_settings.value.enabled) _finished.value = book
    }

    fun dismissFinished() { _finished.value = null }

    fun dismissLookBack(id: String) {
        val next = _seenLookBacks.value + id
        days.edit { putStringSet("seenLookBacks", next) }
        _seenLookBacks.value = next
    }
}
