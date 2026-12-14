package app.folio.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import app.folio.FolioApp
import app.folio.MainActivity
import app.folio.R
import app.folio.goals.GoalSummary
import java.time.format.DateTimeFormatter
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Reading Goals" on the home screen: today's ring, the streak and the week's days, as on Home.
 * Redrawn whenever they change (see Goals) and every 30 minutes, so a new day shows.
 */
class GoalsWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                draw(context, manager, ids)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, GoalsWidget::class.java))
            if (ids.isEmpty()) return
            scope.launch { draw(context.applicationContext, manager, ids) }
        }

        private suspend fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val goals = (context.applicationContext as FolioApp).container.goals
            val summary = withTimeoutOrNull(10_000) { goals.summary.filterNotNull().first() }
            val views = RemoteViews(context.packageName, R.layout.widget_goals)
            views.setOnClickPendingIntent(R.id.widget_goal_root, openIntent(context))
            val density = context.resources.displayMetrics.density
            if (!goals.settings.value.enabled || summary == null) {
                views.setTextViewText(R.id.widget_goal_minutes, "")
                views.setTextViewText(R.id.widget_goal_status, if (summary == null) "" else "Reading Goals are off")
                views.setTextViewText(R.id.widget_goal_streak, if (summary == null) "" else "Turn them on in Settings")
                views.setImageViewBitmap(R.id.widget_goal_ring, ring(context, 0f, density))
                views.setViewVisibility(R.id.widget_goal_week, View.GONE)
            } else {
                val minutes = floor(summary.todayMinutes).toInt()
                views.setTextViewText(R.id.widget_goal_minutes, "$minutes")
                views.setTextViewText(R.id.widget_goal_status, status(summary, minutes))
                views.setTextViewText(R.id.widget_goal_streak, streak(summary))
                views.setImageViewBitmap(R.id.widget_goal_ring, ring(context, summary.todayProgress, density))
                views.setViewVisibility(R.id.widget_goal_week, View.VISIBLE)
                views.setImageViewBitmap(R.id.widget_goal_week, week(context, summary, density))
                views.setContentDescription(
                    R.id.widget_goal_root,
                    "Reading goals: $minutes of ${summary.dailyTarget} minutes today, ${streak(summary)}",
                )
            }
            manager.updateAppWidget(ids, views)
        }

        private fun status(s: GoalSummary, minutes: Int) = when {
            s.pausedUntil != null -> "Paused until ${s.pausedUntil.format(DateTimeFormatter.ofPattern("MMM d"))}"
            s.todayMet -> "Goal met"
            s.restToday -> "Rest day"
            else -> "of ${s.dailyTarget} min"
        }.let { if (s.todayMet || s.restToday || s.pausedUntil != null) it else "$minutes $it" }

        private fun streak(s: GoalSummary) = when (s.streak) {
            0 -> "Start a streak today"
            1 -> "1-day streak"
            else -> "${s.streak}-day streak"
        }

        private fun ring(context: Context, progress: Float, density: Float): Bitmap {
            val size = (60 * density).toInt()
            val stroke = 7 * density
            val bitmap = createBitmap(size, size)
            val canvas = Canvas(bitmap)
            val box = RectF(stroke / 2, stroke / 2, size - stroke / 2, size - stroke / 2)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                color = ContextCompat.getColor(context, R.color.widget_track)
            }
            canvas.drawArc(box, 0f, 360f, false, paint)
            if (progress > 0f) {
                paint.color = ContextCompat.getColor(context, R.color.widget_accent)
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawArc(box, -90f, 360f * progress, false, paint)
            }
            return bitmap
        }

        /** Monday to Sunday: filled for a goal met, a small dot for a rest day, a ring for today. */
        private fun week(context: Context, s: GoalSummary, density: Float): Bitmap {
            val dot = 18 * density
            val gap = 10 * density
            val bitmap = createBitmap(((dot * 7) + gap * 6).toInt(), (dot + 2 * density).toInt())
            val canvas = Canvas(bitmap)
            val accent = ContextCompat.getColor(context, R.color.widget_accent)
            val track = ContextCompat.getColor(context, R.color.widget_track)
            val label = ContextCompat.getColor(context, R.color.widget_label)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            s.week.forEachIndexed { i, day ->
                val cx = i * (dot + gap) + dot / 2
                val cy = bitmap.height / 2f
                val r = dot / 2 - density
                when {
                    day.met -> { paint.style = Paint.Style.FILL; paint.color = accent; canvas.drawCircle(cx, cy, r, paint) }
                    else -> {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 1.5f * density
                        paint.color = if (day.date == s.today) label else track
                        canvas.drawCircle(cx, cy, r, paint)
                        if (day.rest) { paint.style = Paint.Style.FILL; paint.color = track; canvas.drawCircle(cx, cy, r / 3, paint) }
                    }
                }
            }
            return bitmap
        }

        private fun openIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            3200,
            Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
