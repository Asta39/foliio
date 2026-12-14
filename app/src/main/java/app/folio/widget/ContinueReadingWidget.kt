package app.folio.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.View
import android.widget.RemoteViews
import app.folio.FolioApp
import app.folio.MainActivity
import app.folio.R
import app.folio.data.user.LibraryBook
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * "Continue Reading" on the home screen: the most recently opened book that isn't finished, its
 * cover and progress. Tapping opens it at the saved place. Redrawn when the reader closes a book.
 */
class ContinueReadingWidget : AppWidgetProvider() {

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
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Redraw every placed widget, e.g. after the reader saves a new position. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ContinueReadingWidget::class.java))
            if (ids.isEmpty()) return
            scope.launch { draw(context.applicationContext, manager, ids) }
        }

        private suspend fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val app = context.applicationContext as FolioApp
            val book = app.container.db.library().continueReading()
            val views = RemoteViews(context.packageName, R.layout.widget_continue)
            if (book == null) {
                views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_empty_title))
                views.setTextViewText(R.id.widget_author, context.getString(R.string.widget_empty_body))
                views.setInt(R.id.widget_author, "setMaxLines", 3)
                views.setViewVisibility(R.id.widget_progress, View.GONE)
                views.setViewVisibility(R.id.widget_percent, View.GONE)
                views.setImageViewBitmap(R.id.widget_cover, null)
                views.setOnClickPendingIntent(R.id.widget_root, openIntent(context, null))
            } else {
                val percent = (book.progression * 100).roundToInt().coerceIn(0, 100)
                views.setTextViewText(R.id.widget_title, book.title)
                views.setTextViewText(R.id.widget_author, book.author.ifBlank { if (book.isPdf) "PDF" else "" })
                views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                views.setViewVisibility(R.id.widget_percent, View.VISIBLE)
                views.setProgressBar(R.id.widget_progress, 1000, (book.progression * 1000).roundToInt(), false)
                views.setTextViewText(R.id.widget_percent, "$percent%")
                views.setContentDescription(R.id.widget_root, "Continue reading ${book.title}, $percent percent")
                views.setImageViewBitmap(R.id.widget_cover, cover(book))
                views.setOnClickPendingIntent(R.id.widget_root, openIntent(context, book.id))
            }
            manager.updateAppWidget(ids, views)
        }

        /** The cover, scaled to the widget's size: RemoteViews bitmaps must stay small. */
        private fun cover(book: LibraryBook): Bitmap? {
            val path = book.coverPath ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 200) sample *= 2
            return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }

        private fun openIntent(context: Context, bookId: Long?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (bookId != null) intent.putExtra(MainActivity.EXTRA_OPEN_BOOK, bookId)
            return PendingIntent.getActivity(
                context,
                bookId?.toInt() ?: 0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
