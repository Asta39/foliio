package app.folio.goals

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.folio.FolioApp
import app.folio.MainActivity
import app.folio.R
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Goal notifications, both off until the reader turns them on in Settings, each on its own
 * channel so Android's settings can tell them apart. Never a badge on the app icon, never more
 * than one reminder a day, and nothing that scolds.
 */
object GoalNotifications {
    const val CHANNEL_COMPLETION = "goal_completion"
    const val CHANNEL_COACHING = "goal_coaching"
    private const val ID_COMPLETION = 3101
    private const val ID_COACHING = 3102

    /** Whether Android will show Folio's notifications at all. */
    fun allowed(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun completion(context: Context, moment: GoalMoment) {
        val (title, text) = when (moment) {
            is GoalMoment.DailyGoal -> when {
                moment.record -> "New reading record" to "${moment.streak} days in a row. Your longest streak yet."
                moment.streak > 1 -> "Daily goal met" to "${moment.target} minutes today. ${moment.streak}-day streak."
                else -> "Daily goal met" to "${moment.target} minutes today."
            }
            is GoalMoment.YearGoal -> "Reading goal reached" to
                "You've finished ${moment.books} ${if (moment.books == 1) "book" else "books"} in ${moment.year}."
        }
        post(context, CHANNEL_COMPLETION, ID_COMPLETION, title, text, openIntent(context, null))
    }

    fun coaching(context: Context, summary: GoalSummary, bookTitle: String?, bookId: Long?) {
        val next = summary.streak + 1
        val text = "Read ${summary.dailyTarget} ${if (summary.dailyTarget == 1) "minute" else "minutes"} today to make it $next days in a row." +
            (bookTitle?.let { " Pick up $it where you left off." } ?: "")
        post(context, CHANNEL_COACHING, ID_COACHING, "A few minutes of reading?", text, openIntent(context, bookId))
    }

    private fun post(context: Context, channel: String, id: Int, title: String, text: String, open: PendingIntent) {
        if (!allowed(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_book)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setNumber(0)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .build()
        @Suppress("MissingPermission") // checked in allowed()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        listOf(
            NotificationChannel(CHANNEL_COMPLETION, "Goal Completion", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When you meet your daily goal, set a streak record or reach the year's goal while Folio is closed."
            },
            NotificationChannel(CHANNEL_COACHING, "Coaching", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "One evening reminder, only when today's reading would carry on a streak."
            },
        ).forEach {
            it.setShowBadge(false)
            manager.createNotificationChannel(it)
        }
    }

    private fun openIntent(context: Context, bookId: Long?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (bookId != null) intent.putExtra(MainActivity.EXTRA_OPEN_BOOK, bookId)
        return PendingIntent.getActivity(context, 3100 + (bookId?.toInt() ?: 0), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

/**
 * Coaching: once each evening at [AT], a gentle reminder, sent only when there's a streak to carry
 * on, today's goal isn't met, today isn't a rest day or paused, and Folio isn't open.
 */
class CoachingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as FolioApp).container
        val goals = container.goals
        val settings = goals.settings.value
        if (!settings.enabled || !settings.coaching) return Result.success()
        val summary = withTimeoutOrNull(10_000) { goals.summary.filterNotNull().first() }
        if (summary != null && shouldRemind(summary) && !container.isForeground) {
            val book = container.db.library().continueReading()
            GoalNotifications.coaching(applicationContext, summary, book?.title, book?.id)
        }
        schedule(applicationContext, on = true, policy = ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        val AT: LocalTime = LocalTime.of(19, 30)
        private const val NAME = "goal-coaching"

        fun shouldRemind(s: GoalSummary) = s.streak > 0 && !s.todayMet && !s.restToday && s.pausedUntil == null

        /** On: the next evening reminder is queued. Off: any queued one is dropped. */
        fun schedule(context: Context, on: Boolean, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
            val work = WorkManager.getInstance(context)
            if (!on) return run { work.cancelUniqueWork(NAME) }
            val now = LocalDateTime.now()
            var next = now.toLocalDate().atTime(AT)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val request = OneTimeWorkRequestBuilder<CoachingWorker>()
                .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
                .build()
            work.enqueueUniqueWork(NAME, policy, request)
        }
    }
}
