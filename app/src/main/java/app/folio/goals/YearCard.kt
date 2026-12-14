package app.folio.goals

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import app.folio.data.user.LibraryBook
import java.io.File
import java.time.format.TextStyle
import java.util.Locale

/**
 * The Year in Reading as a picture to share: a 4:5 card (fits Instagram and Messages) in Folio's
 * paper colours, with the year's numbers and up to five covers. Drawn on the phone; written to the
 * cache's share folder, which is all the FileProvider exposes.
 */
internal object YearCard {
    private const val W = 1080
    private const val H = 1350
    private val paper = 0xFFF7F0E1.toInt()
    private val ink = 0xFF2B241C.toInt()
    private val soft = 0xFF7A6A58.toInt()
    private val orange = 0xFFE2632D.toInt()

    fun render(context: Context, year: YearInReading, books: List<LibraryBook>): Uri? = runCatching {
        val bitmap = createBitmap(W, H)
        val c = Canvas(bitmap)
        c.drawColor(paper)
        val serif = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        val sans = Typeface.create("sans-serif", Typeface.NORMAL)
        val sansBold = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        p.typeface = sansBold; p.textSize = 40f; p.color = orange; p.letterSpacing = 0.12f
        c.drawText("MY YEAR IN READING", 96f, 170f, p)
        p.letterSpacing = 0f
        p.typeface = serif; p.textSize = 190f; p.color = ink
        c.drawText("${year.year}", 88f, 350f, p)

        val stats = listOf(
            hoursText(year.minutes) to if (year.minutes < 60) "minutes read" else "hours read",
            "${year.books.size}" to if (year.books.size == 1) "book finished" else "books finished",
            "${year.daysRead}" to if (year.daysRead == 1) "day with a book" else "days with a book",
            "${year.longestStreak}" to "day best streak",
        )
        stats.forEachIndexed { i, (value, label) ->
            val x = 96f + (i % 2) * 460f
            val y = 520f + (i / 2) * 210f
            p.typeface = serif; p.textSize = 110f; p.color = ink
            c.drawText(value, x, y, p)
            p.typeface = sans; p.textSize = 38f; p.color = soft
            c.drawText(label, x, y + 56f, p)
        }

        // Covers along the bottom, each with a soft shadow.
        val covers = books.takeLast(5).mapNotNull { b -> b.coverPath?.let { decode(it) } }
        if (covers.isNotEmpty()) {
            val h = 300f
            val w = h * 2 / 3
            val gap = 28f
            var x = (W - (covers.size * w + (covers.size - 1) * gap)) / 2
            val top = 900f
            val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
            covers.forEach { cover ->
                c.drawRoundRect(RectF(x + 6, top + 10, x + w + 6, top + h + 10), 10f, 10f, shadow)
                c.drawBitmap(cover, null, RectF(x, top, x + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
                x += w + gap
            }
        }

        p.typeface = sans; p.textSize = 34f; p.color = soft
        year.topMonth?.let {
            c.drawText("Most reading in ${it.getDisplayName(TextStyle.FULL, Locale.getDefault())}", 96f, if (covers.isEmpty()) 1000f else 860f, p)
        }
        p.typeface = sansBold; p.color = orange
        c.drawText("Read with Folio", 96f, 1280f, p)

        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "year-${year.year}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.share", file)
    }.getOrNull()

    private fun decode(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 300) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
