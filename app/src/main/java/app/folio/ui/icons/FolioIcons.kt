package app.folio.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Small hand-drawn icon set for glyphs Material's core icons don't cover.
 * SF Symbols are licensed for Apple platforms only, so they are not used.
 */
object FolioIcons {

    val Library: ImageVector by lazy {
        ImageVector.Builder("Library", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                // Three upright books and one leaning book.
                moveTo(3f, 4f); lineTo(6f, 4f); lineTo(6f, 20f); lineTo(3f, 20f); close()
                moveTo(7.5f, 6f); lineTo(10.5f, 6f); lineTo(10.5f, 20f); lineTo(7.5f, 20f); close()
                moveTo(12f, 4f); lineTo(15f, 4f); lineTo(15f, 20f); lineTo(12f, 20f); close()
                moveTo(16.2f, 6.6f); lineTo(19.1f, 5.8f); lineTo(22.6f, 19.2f); lineTo(19.7f, 20f); close()
            }
        }.build()
    }

    val MoreHorizontal: ImageVector by lazy {
        ImageVector.Builder("More", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                listOf(5f, 12f, 19f).forEach { cx ->
                    moveTo(cx + 2f, 12f)
                    arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx - 2f, y1 = 12f)
                    arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx + 2f, y1 = 12f)
                    close()
                }
            }
        }.build()
    }

    val Bookmark: ImageVector by lazy {
        ImageVector.Builder("Bookmark", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineJoin = StrokeJoin.Round,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(6f, 3f); lineTo(18f, 3f); lineTo(18f, 21f); lineTo(12f, 16.5f); lineTo(6f, 21f); close()
            }
        }.build()
    }

    val BookmarkFilled: ImageVector by lazy {
        ImageVector.Builder("BookmarkFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 3f); lineTo(18f, 3f); lineTo(18f, 21f); lineTo(12f, 16.5f); lineTo(6f, 21f); close()
            }
        }.build()
    }

    val Back: ImageVector by lazy {
        ImageVector.Builder("Back", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineJoin = StrokeJoin.Round,
                strokeLineCap = StrokeCap.Round,
            ) {
                // Rounded "return" arrow, used for "go back to previous location".
                moveTo(9f, 5f); lineTo(4f, 10f); lineTo(9f, 15f)
                moveTo(4f, 10f); lineTo(14f, 10f)
                curveTo(17.9f, 10f, 20f, 12.1f, 20f, 15f)
                curveTo(20f, 17.9f, 17.9f, 20f, 15f, 20f)
                lineTo(12f, 20f)
            }
        }.build()
    }

    private fun stroked(name: String, width: Float = 2f, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = width, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round, pathBuilder = block)
        }.build()

    private fun filled(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply { path(fill = SolidColor(Color.Black), pathBuilder = block) }.build()

    /** A speaker with two sound waves, for Read Aloud. */
    val Speaker: ImageVector by lazy {
        ImageVector.Builder("Speaker", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(3f, 9f); lineTo(7f, 9f); lineTo(12f, 4.5f); lineTo(12f, 19.5f); lineTo(7f, 15f); lineTo(3f, 15f); close()
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round) {
                moveTo(15.5f, 9f); arcTo(4f, 4f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 15.5f, y1 = 15f)
                moveTo(18f, 6.5f); arcTo(7.5f, 7.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 18f, y1 = 17.5f)
            }
        }.build()
    }

    val Play: ImageVector by lazy { filled("Play") { moveTo(7f, 4.5f); lineTo(19.5f, 12f); lineTo(7f, 19.5f); close() } }

    val Pause: ImageVector by lazy {
        filled("Pause") {
            moveTo(6.5f, 4.5f); lineTo(10f, 4.5f); lineTo(10f, 19.5f); lineTo(6.5f, 19.5f); close()
            moveTo(14f, 4.5f); lineTo(17.5f, 4.5f); lineTo(17.5f, 19.5f); lineTo(14f, 19.5f); close()
        }
    }

    /** A circular arrow turning back, for "back 15 seconds". The number is drawn as text inside it. */
    val Rewind: ImageVector by lazy {
        stroked("Rewind", 1.8f) {
            moveTo(12f, 3.5f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 4.64f, y1 = 7.75f)
            moveTo(14.5f, 1f); lineTo(12f, 3.5f); lineTo(14.5f, 6f)
        }
    }

    val Forward: ImageVector by lazy {
        stroked("Forward", 1.8f) {
            moveTo(12f, 3.5f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = false, x1 = 19.36f, y1 = 7.75f)
            moveTo(9.5f, 1f); lineTo(12f, 3.5f); lineTo(9.5f, 6f)
        }
    }

    val PreviousTrack: ImageVector by lazy {
        filled("Previous") {
            moveTo(5f, 5f); lineTo(7.5f, 5f); lineTo(7.5f, 19f); lineTo(5f, 19f); close()
            moveTo(19f, 5f); lineTo(19f, 19f); lineTo(8.5f, 12f); close()
        }
    }

    val NextTrack: ImageVector by lazy {
        filled("Next") {
            moveTo(16.5f, 5f); lineTo(19f, 5f); lineTo(19f, 19f); lineTo(16.5f, 19f); close()
            moveTo(5f, 5f); lineTo(15.5f, 12f); lineTo(5f, 19f); close()
        }
    }

    /** Sleep timer. */
    val Moon: ImageVector by lazy {
        stroked("Moon") {
            moveTo(20f, 14.5f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 9.5f, y1 = 4f)
            arcTo(7f, 7f, 0f, isMoreThanHalf = false, isPositiveArc = false, x1 = 20f, y1 = 14.5f)
            close()
        }
    }

    val Headphones: ImageVector by lazy {
        stroked("Headphones") {
            moveTo(4f, 17f); lineTo(4f, 12f)
            arcTo(8f, 8f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 20f, y1 = 12f)
            lineTo(20f, 17f)
            moveTo(4f, 14f); lineTo(7f, 14f); lineTo(7f, 20f); lineTo(5f, 20f); curveTo(4.4f, 20f, 4f, 19.6f, 4f, 19f); close()
            moveTo(20f, 14f); lineTo(17f, 14f); lineTo(17f, 20f); lineTo(19f, 20f); curveTo(19.6f, 20f, 20f, 19.6f, 20f, 19f); close()
        }
    }

    /** An arrow into a tray. */
    val Download: ImageVector by lazy {
        stroked("Download") {
            moveTo(12f, 3.5f); lineTo(12f, 15f)
            moveTo(7f, 10.5f); lineTo(12f, 15.5f); lineTo(17f, 10.5f)
            moveTo(4.5f, 15.5f); lineTo(4.5f, 19.5f); lineTo(19.5f, 19.5f); lineTo(19.5f, 15.5f)
        }
    }

    /** A tick in a circle: saved on the phone. */
    val Downloaded: ImageVector by lazy {
        stroked("Downloaded") {
            moveTo(21f, 12f)
            arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 3f, y1 = 12f)
            arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 21f, y1 = 12f)
            moveTo(7.8f, 12.3f); lineTo(10.6f, 15f); lineTo(16.2f, 9.2f)
        }
    }

    /** A box with an arrow out of it. */
    val Share: ImageVector by lazy {
        stroked("Share") {
            moveTo(12f, 3f); lineTo(12f, 14.5f)
            moveTo(8f, 7f); lineTo(12f, 3f); lineTo(16f, 7f)
            moveTo(8.5f, 10f); lineTo(6f, 10f); lineTo(6f, 21f); lineTo(18f, 21f); lineTo(18f, 10f); lineTo(15.5f, 10f)
        }
    }

    /** A pen over a line, for notes. */
    val Note: ImageVector by lazy {
        stroked("Note") {
            moveTo(4f, 20f); lineTo(20f, 20f)
            moveTo(14.5f, 4.5f); lineTo(17.5f, 7.5f); lineTo(9f, 16f); lineTo(5.5f, 16.5f); lineTo(6f, 13f); close()
        }
    }
}
