package app.folio.ui.listen

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import app.folio.ui.theme.Folio
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The cover's colours as a soft wash behind the top of the player, like Apple Music's Now Playing:
 * the cover shrunk to a few pixels, its colours lifted a little, then stretched and blurred across
 * the screen. Behind the cover it's barely veiled, so the colours stay rich. From just above the
 * title it eases into the page colour: by the title as much as this cover needs for the text to
 * read (see [veilFor]), and wholly by its bottom edge, so the controls below sit on plain Light or
 * Dark, as under the Home banner.
 *
 * @param textTop how far down the wash the title starts.
 */
@Composable
fun CoverWash(coverUrl: String?, textTop: Dp, modifier: Modifier = Modifier) {
    val dark = Folio.isDark
    val page = Folio.colors.background
    val context = LocalContext.current
    val wash by produceState<Wash?>(null, coverUrl, dark) {
        value = coverUrl?.let { url ->
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(WASH_W, WASH_H)
                    .allowHardware(false)
                    .build()
                val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return@runCatching null
                withContext(Dispatchers.Default) {
                    val small = result.image.toBitmap().scale(WASH_W, WASH_H)
                    val pixels = IntArray(WASH_W * WASH_H).also { small.getPixels(it, 0, WASH_W, 0, 0, WASH_W, WASH_H) }
                    saturate(pixels, SATURATION)
                    val out = Bitmap.createBitmap(pixels, WASH_W, WASH_H, Bitmap.Config.ARGB_8888)
                    Wash(out.asImageBitmap(), veilFor(pixels, dark, floor = MIN_AT_TEXT))
                }
            }.getOrNull()
        }
    }
    Box(modifier.clipToBounds()) {
        val w = wash
        if (w != null) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    // Overscan, so the blur's soft edges fall off-screen.
                    .graphicsLayer { scaleX = 1.3f; scaleY = 1.3f }
                    .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(48.dp) else Modifier),
            ) {
                drawImage(
                    w.image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(WASH_W, WASH_H),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = FilterQuality.High,
                )
            }
        }
        val atText = maxOf(w?.veil ?: 0f, MIN_AT_TEXT)
        Box(
            Modifier.fillMaxSize().drawBehind {
                val h = size.height
                val text = textTop.toPx().coerceIn(0f, h)
                fun at(y: Float) = (y / h).coerceIn(0f, 1f)
                // Eased stops, like the Home banner's fade, so there's no visible band.
                drawRect(
                    Brush.verticalGradient(
                        0f to page.copy(alpha = FLOOR),
                        at(text - 140.dp.toPx()) to page.copy(alpha = FLOOR),
                        at(text - 70.dp.toPx()) to page.copy(alpha = FLOOR + (atText - FLOOR) * 0.35f),
                        at(text) to page.copy(alpha = atText),
                        at(text + (h - text) * 0.55f) to page.copy(alpha = maxOf(atText, 0.94f)),
                        1f to page,
                        startY = 0f,
                        endY = h,
                    ),
                )
            },
        )
    }
}

private class Wash(val image: ImageBitmap, val veil: Float)

private const val WASH_W = 12
private const val WASH_H = 18
private const val SATURATION = 1.5f
/** The veil behind the cover and the top buttons: just enough to soften it. */
private const val FLOOR = 0.12f
/** The least page colour behind the title, whatever the cover. */
private const val MIN_AT_TEXT = 0.55f

/**
 * How much page colour to lay over the wash so the label colour (white in Dark, black in Light)
 * reaches [target] contrast on at least nine in ten of its pixels. At least [floor], so the wash is
 * always a little softened. Works on the actual blend, in sRGB, as the screen draws it.
 *
 * @param pixels ARGB colours of the shrunk cover.
 */
internal fun veilFor(pixels: IntArray, dark: Boolean, target: Double = 5.5, floor: Float = 0.22f): Float {
    if (pixels.isEmpty()) return floor
    fun passes(a: Float): Boolean {
        val ok = pixels.count { p ->
            val l = luminance(blend(p shr 16 and 0xFF, a, dark), blend(p shr 8 and 0xFF, a, dark), blend(p and 0xFF, a, dark))
            // Contrast of white text (Dark) or black text (Light) on this pixel.
            val contrast = if (dark) 1.05 / (l + 0.05) else (l + 0.05) / 0.05
            contrast >= target
        }
        return ok >= pixels.size * 0.9
    }
    if (passes(floor)) return floor
    var lo = floor
    var hi = 1f
    repeat(18) {
        val mid = (lo + hi) / 2
        if (passes(mid)) hi = mid else lo = mid
    }
    return hi
}

/** A channel (0..255) with the page colour (black or white) laid over it at [alpha]. */
private fun blend(channel: Int, alpha: Float, dark: Boolean): Double {
    val c = channel / 255.0
    return if (dark) c * (1 - alpha) else c + (1 - c) * alpha
}

/** WCAG relative luminance from sRGB channels in 0..1. */
internal fun luminance(r: Double, g: Double, b: Double): Double {
    fun lin(c: Double) = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
}

/** Pushes each colour away from its own grey by [amount] (1 = unchanged), in place. */
internal fun saturate(pixels: IntArray, amount: Float) {
    for (i in pixels.indices) {
        val p = pixels[i]
        val r = p shr 16 and 0xFF
        val g = p shr 8 and 0xFF
        val b = p and 0xFF
        val grey = 0.2126f * r + 0.7152f * g + 0.0722f * b
        fun push(c: Int) = (grey + (c - grey) * amount).toInt().coerceIn(0, 255)
        pixels[i] = (p and 0xFF000000.toInt()) or (push(r) shl 16) or (push(g) shl 8) or push(b)
    }
}
