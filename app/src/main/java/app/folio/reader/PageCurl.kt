package app.folio.reader

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntSize
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

enum class TurnDirection { Forward, Backward }

/**
 * Page turns drawn as a sheet of paper curling over from the corner.
 *
 * The reader's pages are WebViews, which can't be drawn twice or bent, so a turn works on a
 * picture: the screen is copied, the copy is laid over the page, the real page turns underneath
 * at once, and then the copy curls away to reveal it (or, going back, the new page curls in over
 * the copy). The sheet follows the finger while dragging and finishes or springs back on release.
 */
@Stable
class PageCurlState internal constructor(private val scope: CoroutineScope) {
    internal var snapshot by mutableStateOf<ImageBitmap?>(null)
    internal var direction by mutableStateOf(TurnDirection.Forward)
    /** 0: the turning sheet lies flat. 1: it has turned right over and gone. */
    internal val progress = Animatable(0f)

    internal var capture: suspend () -> ImageBitmap? = { null }
    internal var move: suspend (TurnDirection) -> Unit = {}
    internal var prepare: suspend () -> Unit = {}

    private var job: Job? = null
    private var finger = 0f
    private var released = true
    private var commit = true

    val turning: Boolean get() = job?.isActive == true

    /** Turns a page with the full animation (a tap on the edge). */
    fun turn(direction: TurnDirection) {
        if (turning) return
        start(direction, interactive = false)
    }

    internal fun start(direction: TurnDirection, interactive: Boolean) {
        if (turning) return
        finger = 0f
        released = !interactive
        commit = true
        job = scope.launch {
            prepare()
            val picture = capture()
            if (picture == null) {
                move(direction)
                return@launch
            }
            this@PageCurlState.direction = direction
            // Going forward the old page is the sheet that turns (lying flat at first);
            // going back the new page turns in from the left, starting fully turned away.
            progress.snapTo(if (direction == TurnDirection.Forward) 0f else 1f)
            snapshot = picture
            withFrameNanos { } // the copy is on screen before the real page moves
            withFrameNanos { }
            move(direction)
            delay(80) // let the WebView draw the new page under the copy
            while (!released) {
                val turned = finger.coerceIn(0f, 1f)
                progress.snapTo(if (direction == TurnDirection.Forward) turned else 1f - turned)
                withFrameNanos { }
            }
            val done = if (direction == TurnDirection.Forward) 1f else 0f
            val undone = 1f - done
            val target = if (commit) done else undone
            val remaining = abs(target - progress.value)
            progress.animateTo(target, tween((520 * remaining).toInt().coerceIn(120, 520), easing = CubicBezierEasing(0.3f, 0.1f, 0.25f, 1f)))
            if (!commit) {
                move(if (direction == TurnDirection.Forward) TurnDirection.Backward else TurnDirection.Forward)
                delay(120)
            }
            snapshot = null
        }
    }

    internal fun drag(fraction: Float) { finger = fraction }

    internal fun release(commit: Boolean) {
        this.commit = commit
        released = true
    }
}

@Composable
fun rememberPageCurlState(
    window: Window?,
    move: suspend (TurnDirection) -> Unit,
    prepare: suspend () -> Unit,
): PageCurlState {
    val scope = rememberCoroutineScope()
    val state = remember { PageCurlState(scope) }
    val latestMove by rememberUpdatedState(move)
    val latestPrepare by rememberUpdatedState(prepare)
    val buffer = remember { CaptureBuffer() }
    state.capture = { window?.let { captureWindow(it, buffer) } }
    state.move = { latestMove(it) }
    state.prepare = { latestPrepare() }
    return state
}

/** One screen-sized buffer, reused for every turn: a new 10 MB bitmap each time set off garbage collection mid-turn. */
private class CaptureBuffer {
    var bitmap: Bitmap? = null
    fun sized(width: Int, height: Int): Bitmap =
        bitmap?.takeIf { it.width == width && it.height == height && !it.isRecycled }
            ?: createBitmap(width, height).also { bitmap = it }
}

/**
 * A copy of what's on screen now, already on the GPU. Null if the system can't provide one.
 *
 * The copy is turned into a hardware bitmap on a background thread. Drawn as an ordinary bitmap,
 * the first frame of the turn would have to upload all 10 MB of it, and that frame came late.
 */
private suspend fun captureWindow(window: Window, buffer: CaptureBuffer): ImageBitmap? {
    val view = window.decorView
    if (view.width == 0 || view.height == 0) return null
    val bitmap = buffer.sized(view.width, view.height)
    val copied = suspendCancellableCoroutine { cont ->
        runCatching {
            PixelCopy.request(window, bitmap, { result ->
                if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS)
            }, Handler(Looper.getMainLooper()))
        }.onFailure { if (cont.isActive) cont.resume(false) }
    }
    if (!copied) return null
    val onGpu = withContext(Dispatchers.Default) { bitmap.copy(Bitmap.Config.HARDWARE, false) }
    return (onGpu ?: bitmap.also { it.prepareToDraw() }).asImageBitmap()
}

/** The page's print showing faintly through the back of the turning sheet. */
private val showThrough = android.graphics.Paint().apply { alpha = 26; isFilterBitmap = true }

/**
 * Wraps the page: horizontal swipes turn it with the curl (following the finger) instead of
 * sliding. Vertical drags, long presses (text selection) and pinches pass through untouched.
 */
@Composable
fun PageCurlHost(
    state: PageCurlState?,
    paper: Color,
    canTurn: (TurnDirection) -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val latestCanTurn by rememberUpdatedState(canTurn)
    Box(
        modifier
            .fillMaxSize()
            .then(
                if (state == null) Modifier else Modifier.pointerInput(state) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        // Seen before the page itself, so a swipe can be taken over before it scrolls.
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (state.turning) {
                            down.consume()
                            return@awaitEachGesture
                        }
                        var total = Offset.Zero
                        var direction: TurnDirection? = null
                        val velocity = VelocityTracker()
                        velocity.addPosition(down.uptimeMillis, down.position)
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (direction == null && event.changes.size > 1) return@awaitEachGesture // a pinch
                            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                            if (!change.pressed) {
                                if (direction != null) {
                                    change.consume()
                                    val v = velocity.calculateVelocity().x
                                    val turned = if (direction == TurnDirection.Forward) -total.x else total.x
                                    val fling = if (direction == TurnDirection.Forward) -v else v
                                    state.release(commit = fling > 600f || (turned > size.width * 0.25f && fling > -600f))
                                }
                                return@awaitEachGesture
                            }
                            total += change.positionChange()
                            velocity.addPosition(change.uptimeMillis, change.position)
                            if (direction == null) {
                                // A finger held still is starting a text selection: leave it alone.
                                if (change.uptimeMillis - down.uptimeMillis > 350 && total.getDistance() < slop) return@awaitEachGesture
                                if (abs(total.y) > slop && abs(total.y) > abs(total.x)) return@awaitEachGesture
                                if (abs(total.x) > slop && abs(total.x) > abs(total.y) * 1.3f) {
                                    val d = if (total.x < 0) TurnDirection.Forward else TurnDirection.Backward
                                    if (!latestCanTurn(d)) return@awaitEachGesture
                                    direction = d
                                    state.start(d, interactive = true)
                                }
                            }
                            if (direction != null) {
                                change.consume()
                                val turned = if (direction == TurnDirection.Forward) -total.x else total.x
                                state.drag(turned / size.width * 0.9f)
                            }
                        }
                    }
                },
            ),
    ) {
        content()
        if (state != null) PageCurlOverlay(state, paper)
    }
}

@Composable
private fun PageCurlOverlay(state: PageCurlState, paper: Color) {
    val picture = state.snapshot ?: return
    val p = state.progress.value
    Canvas(Modifier.fillMaxSize()) { drawCurl(picture, p, state.direction, paper) }
}

/** Unit vector, or null for a zero vector. */
private fun Offset.unit(): Offset? {
    val l = sqrt(x * x + y * y)
    return if (l < 0.001f) null else Offset(x / l, y / l)
}

private fun dot(a: Offset, b: Offset) = a.x * b.x + a.y * b.y

/** The part of a convex polygon on the side of a line where dot(X - m, n) has [sign]. */
private fun clip(polygon: List<Offset>, m: Offset, n: Offset, sign: Float): List<Offset> {
    val out = ArrayList<Offset>()
    for (i in polygon.indices) {
        val a = polygon[i]
        val b = polygon[(i + 1) % polygon.size]
        val da = dot(a - m, n) * sign
        val db = dot(b - m, n) * sign
        if (da >= 0) out += a
        if ((da >= 0) != (db >= 0)) out += a + (b - a) * (da / (da - db))
    }
    return out
}

private fun pathOf(points: List<Offset>) = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
    close()
}

private fun DrawScope.drawCurl(picture: ImageBitmap, progress: Float, direction: TurnDirection, paper: Color) {
    val w = size.width
    val h = size.height
    val dst = IntSize(w.toInt(), h.toInt())
    // The sheet's bottom-right corner travels from the right edge to past the left one, lifting
    // a little on the way, so the fold runs diagonally and then straightens. It goes a little
    // further than a page-width beyond, so the sheet is fully gone before the turn ends, and
    // the shadows fade over the last stretch rather than lingering at the spine.
    val corner = Offset(w, h)
    val tip = Offset(w - progress * 2.15f * w, h - sin(PI * progress.coerceAtMost(1f)).toFloat() * h * 0.16f)
    val fade = ((1f - progress) / 0.2f).coerceIn(0f, 1f)
    val n = (corner - tip).unit()
    if (n == null) {
        // Not lifted at all: going forward that's the old page lying flat; back, the new page is.
        if (direction == TurnDirection.Forward) drawImage(picture, dstSize = dst)
        return
    }
    val m = (corner + tip) / 2f
    val page = listOf(Offset(0f, 0f), Offset(w, 0f), Offset(w, h), Offset(0f, h))
    val lifted = clip(page, m, n, 1f) // the part of the sheet that has come up off the page
    val flat = clip(page, m, n, -1f)
    fun reflect(x: Offset) = x - n * (2f * dot(x - m, n))
    val flap = lifted.map(::reflect) // that part folded over, showing its back

    val turningIsOld = direction == TurnDirection.Forward
    // The old page: where it still lies flat (going forward) or where the new one hasn't covered it yet (going back).
    val oldRegion = if (turningIsOld) flat else lifted
    if (oldRegion.size >= 3) clipPath(pathOf(oldRegion)) { drawImage(picture, dstSize = dst) }

    // Shadow cast by the lifted sheet onto the page beneath it, strongest at the fold.
    val shadowWidth = (w * 0.10f).coerceAtLeast(24f)
    if (lifted.size >= 3) {
        clipPath(pathOf(lifted)) {
            drawRect(Brush.linearGradient(listOf(Color.Black.copy(alpha = 0.32f * fade), Color.Transparent), start = m, end = m + n * shadowWidth))
        }
    }
    if (flap.size < 3) return
    val flapPath = pathOf(flap)
    // A soft shadow under the flap's edge, on the flat page.
    clipPath(pathOf(flat)) {
        drawPath(pathOf(flap.map { it - n * 6f }), Color.Black.copy(alpha = 0.10f * fade))
    }
    clipPath(flapPath) {
        drawRect(paper)
        if (turningIsOld) {
            // The page's own print, faintly showing through from the other side.
            drawIntoCanvas { canvas ->
                val matrix = android.graphics.Matrix().apply {
                    val a = 1 - 2 * n.x * n.x
                    val b = -2 * n.x * n.y
                    val d = 1 - 2 * n.y * n.y
                    val k = 2 * dot(m, n)
                    setValues(floatArrayOf(a, b, k * n.x, b, d, k * n.y, 0f, 0f, 1f))
                    preScale(w / picture.width, h / picture.height)
                }
                canvas.nativeCanvas.drawBitmap(picture.asAndroidBitmap(), matrix, showThrough)
            }
        }
        // Light catching the curve near the fold, falling away toward the sheet's edge.
        drawRect(
            Brush.linearGradient(
                0f to Color.Black.copy(alpha = 0.10f),
                0.25f to Color.White.copy(alpha = 0.10f),
                1f to Color.Black.copy(alpha = 0.06f),
                start = m,
                end = m - n * (w * 0.6f),
            ),
        )
    }
}
