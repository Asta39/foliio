package app.folio.reader

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import app.folio.data.books.PdfDocument
import app.folio.data.books.PdfMatch
import app.folio.data.books.PdfSelection
import app.folio.data.user.Highlight
import kotlin.math.roundToInt
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val MAX_ZOOM = 3f
private val HIGHLIGHT = Color(0x66FFC400)
private val SELECTION = Color(0x553D8BFF)
private val HANDLE = Color(0xFF2F7BF6)
private const val DOUBLE_TAP_ZOOM = 2f

/** A saved highlight on a PDF page, ready to draw: its line boxes in page points. */
data class PdfMark(val id: Long, val page: Int, val rects: List<RectF>, val pageWidth: Int, val color: Int)

/** The PDF highlights among [highlights], by page. EPUB highlights (Readium locators) are skipped. */
fun pdfMarks(highlights: List<Highlight>): Map<Int, List<PdfMark>> = highlights.mapNotNull { h ->
    runCatching {
        val o = JSONObject(h.locatorJson)
        val arr = o.optJSONArray("rects") ?: return@runCatching null
        val rects = (0 until arr.length()).map { i ->
            arr.getJSONArray(i).let { r -> RectF(r.getDouble(0).toFloat(), r.getDouble(1).toFloat(), r.getDouble(2).toFloat(), r.getDouble(3).toFloat()) }
        }
        PdfMark(h.id, o.getInt("page"), rects, o.getInt("w"), h.color)
    }.getOrNull()
}.groupBy { it.page }

/** The page most of the screen is showing: the first visible one unless it has mostly scrolled away. */
private fun LazyListState.currentPage(): Int {
    val info = layoutInfo
    val first = info.visibleItemsInfo.firstOrNull() ?: return firstVisibleItemIndex
    val hiddenAbove = info.viewportStartOffset - first.offset
    return if (hiddenAbove > first.size / 2 && first.index + 1 < info.totalItemsCount) first.index + 1 else first.index
}

/**
 * A PDF as a vertical strip of pages. Zooming re-lays the pages out wider and renders them again
 * at that width, so text stays sharp and scrolling stays one-to-one with the finger. On Android 15
 * and later, pressing and holding selects text, which can be highlighted, noted, copied or shared.
 */
@OptIn(FlowPreview::class)
@Composable
fun PdfPages(
    document: PdfDocument,
    listState: LazyListState,
    startPage: Int,
    highlight: PdfMatch?,
    marks: Map<Int, List<PdfMark>>,
    background: Color,
    onToggleChrome: () -> Unit,
    onPageChanged: (Int) -> Unit,
    onSettledPage: (Int) -> Unit,
    onFirstPageShown: () -> Unit,
    onHighlightTapped: (Long) -> Unit,
    onSelectionAction: (SelectionAction, PdfSelection) -> Unit,
) {
    val horizontal = rememberScrollState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var zoom by remember { mutableFloatStateOf(1f) }
    // Proportions of page 1, used for pages not drawn yet so the strip doesn't jump as they arrive.
    var firstAspect by remember { mutableStateOf<Float?>(null) }
    var selection by remember { mutableStateOf<PdfSelection?>(null) }
    // Where each page sits on screen, to find the page under a finger.
    val pageCoords = remember { HashMap<Int, LayoutCoordinates>() }
    var outer by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val currentMarks by rememberUpdatedState(marks)

    LaunchedEffect(listState) {
        snapshotFlow { listState.currentPage() }.distinctUntilChanged().collect { onPageChanged(it) }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.currentPage() }.distinctUntilChanged().debounce(500).collect { onSettledPage(it) }
    }

    /** The page under [at] (in this view's coordinates), and the point on it in pixels. */
    fun pageAt(at: Offset): Pair<Int, Offset>? {
        val root = outer ?: return null
        for ((page, coords) in pageCoords) {
            if (!coords.isAttached) continue
            val local = coords.localPositionOf(root, at)
            if (local.x in 0f..coords.size.width.toFloat() && local.y in 0f..coords.size.height.toFloat()) return page to local
        }
        return null
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(background)) {
        val viewportPx = constraints.maxWidth
        val density = LocalDensity.current
        val pageWidthPx = (viewportPx * zoom).roundToInt()
        val pageWidth = with(density) { pageWidthPx.toDp() }

        // Zoom about a point on screen: keep whatever is under it in place.
        fun zoomTo(target: Float, focus: Offset) {
            val next = target.coerceIn(1f, MAX_ZOOM)
            val ratio = next / zoom
            if (ratio == 1f) return
            val newX = ((horizontal.value + focus.x) * ratio - focus.x).roundToInt()
            val dy = (listState.firstVisibleItemScrollOffset + focus.y) * (ratio - 1f)
            zoom = next
            scope.launch {
                horizontal.scrollTo(newX.coerceAtLeast(0))
                listState.scrollBy(dy)
            }
        }

        // Bring a search hit into view, a third of the way down the screen.
        val viewportHeightPx = constraints.maxHeight
        LaunchedEffect(highlight) {
            val hit = highlight ?: return@LaunchedEffect
            val box = hit.bounds.firstOrNull() ?: return@LaunchedEffect
            val scale = pageWidthPx / hit.pageWidth.toFloat()
            listState.scrollToItem(hit.page, ((box.top * scale) - viewportHeightPx / 3f).roundToInt().coerceAtLeast(0))
            if (zoom > 1f) horizontal.scrollTo(((box.left * scale) - viewportPx / 4f).roundToInt().coerceAtLeast(0))
        }

        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { outer = it }
                // Two fingers: zoom. Seen before the list so a pinch never also scrolls it.
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                val change = event.calculateZoom()
                                if (change != 1f) zoomTo(zoom * change, event.calculateCentroid())
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .pointerInput(document) {
                    detectTapGestures(
                        onTap = { at ->
                            when {
                                // A tap away from a selection just clears it.
                                selection != null -> selection = null
                                else -> {
                                    val hit = pageAt(at)?.let { (page, local) ->
                                        val width = pageCoords[page]?.size?.width ?: return@let null
                                        currentMarks[page]?.lastOrNull { m ->
                                            val s = width / m.pageWidth.toFloat()
                                            m.rects.any { r -> local.x in r.left * s - 8f..r.right * s + 8f && local.y in r.top * s - 8f..r.bottom * s + 8f }
                                        }
                                    }
                                    if (hit != null) onHighlightTapped(hit.id) else onToggleChrome()
                                }
                            }
                        },
                        onDoubleTap = { at -> zoomTo(if (zoom > 1.01f) 1f else DOUBLE_TAP_ZOOM, at) },
                        onLongPress = { at ->
                            if (!PdfDocument.canSelect) return@detectTapGestures
                            val (page, local) = pageAt(at) ?: return@detectTapGestures
                            val width = pageCoords[page]?.size?.width ?: return@detectTapGestures
                            scope.launch {
                                @Suppress("NewApi") // canSelect checked above
                                val points = document.pageSize(page) ?: return@launch
                                val s = width / points.width.toFloat()
                                val p = Point((local.x / s).roundToInt(), (local.y / s).roundToInt())
                                @Suppress("NewApi")
                                document.select(page, p, p)?.let {
                                    selection = it
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }
                        },
                    )
                }
                .horizontalScroll(horizontal, enabled = zoom > 1f),
        ) {
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp
            LazyColumn(
                state = listState,
                modifier = Modifier.width(pageWidth).height(this@BoxWithConstraints.maxHeight),
                contentPadding = PaddingValues(top = top, bottom = 72.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(document.pageCount, key = { it }) { index ->
                    PdfPage(
                        document = document,
                        index = index,
                        widthPx = pageWidthPx,
                        placeholderAspect = firstAspect ?: (1f / 1.414f),
                        highlight = highlight?.takeIf { it.page == index },
                        marks = marks[index].orEmpty(),
                        selection = selection?.takeIf { it.page == index },
                        onSelection = { selection = it },
                        onAction = { action ->
                            selection?.let { onSelectionAction(action, it) }
                            selection = null
                        },
                        onPlaced = { coords -> pageCoords[index] = coords },
                        onRendered = { aspect ->
                            if (index == 0 && firstAspect == null) firstAspect = aspect
                            if (index == startPage) onFirstPageShown()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfPage(
    document: PdfDocument,
    index: Int,
    widthPx: Int,
    placeholderAspect: Float,
    highlight: PdfMatch?,
    marks: List<PdfMark>,
    selection: PdfSelection?,
    onSelection: (PdfSelection) -> Unit,
    onAction: (SelectionAction) -> Unit,
    onPlaced: (LayoutCoordinates) -> Unit,
    onRendered: (aspect: Float) -> Unit,
) {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(widthPx) {
        // While a pinch is still changing the width, keep showing the old render stretched.
        if (bitmap != null) delay(150)
        document.render(index, widthPx)?.let {
            bitmap = it
            onRendered(it.width / it.height.toFloat())
        }
    }
    val shown = bitmap
    val aspect = shown?.let { it.width / it.height.toFloat() } ?: placeholderAspect
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .background(Color.White)
            .onSizeChanged { boxSize = it }
            .onGloballyPositioned(onPlaced)
            .semantics { contentDescription = "Page ${index + 1}" },
    ) {
        if (shown != null) {
            Image(shown.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
        if (highlight != null || marks.isNotEmpty() || selection != null) {
            Canvas(Modifier.fillMaxSize()) {
                // Highlighter ink: multiplied into the page, so the text stays black.
                marks.forEach { m ->
                    val s = size.width / m.pageWidth
                    m.rects.forEach { r ->
                        drawRoundRect(
                            Color(m.color).copy(alpha = 0.55f),
                            topLeft = Offset(r.left * s - 1f, r.top * s - 1f),
                            size = Size(r.width() * s + 2f, r.height() * s + 2f),
                            cornerRadius = CornerRadius(3f),
                            blendMode = BlendMode.Multiply,
                        )
                    }
                }
                highlight?.let { h ->
                    val s = size.width / h.pageWidth
                    h.bounds.forEach { r ->
                        drawRect(HIGHLIGHT, topLeft = Offset(r.left * s - 2f, r.top * s - 2f), size = Size(r.width() * s + 4f, r.height() * s + 4f))
                    }
                }
                selection?.let { sel ->
                    val s = size.width / sel.pageWidth
                    sel.bounds.forEach { r ->
                        drawRect(SELECTION, topLeft = Offset(r.left * s, r.top * s), size = Size(r.width() * s, r.height() * s))
                    }
                }
            }
        }
        if (selection != null && boxSize.width > 0) {
            SelectionOverlay(document, selection, boxSize, onSelection, onAction)
        }
    }
}

/** Drag handles at both ends of a selection, and the Highlight · Note · Copy · Share bar above it. */
@Composable
private fun SelectionOverlay(
    document: PdfDocument,
    selection: PdfSelection,
    box: IntSize,
    onSelection: (PdfSelection) -> Unit,
    onAction: (SelectionAction) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val s = box.width / selection.pageWidth.toFloat()
    val first = selection.bounds.first()
    val last = selection.bounds.last()
    var job by remember { mutableStateOf<Job?>(null) }
    val current by rememberUpdatedState(selection)

    // Re-select from a dragged end. Only the newest request matters while the finger moves.
    fun reselect(start: Point, stop: Point) {
        job?.cancel()
        job = scope.launch {
            @Suppress("NewApi") // only reachable once a selection exists, which needs Android 15
            document.select(current.page, start, stop)?.let(onSelection)
        }
    }

    fun toPoint(px: Offset) = Point((px.x / s).roundToInt(), (px.y / s).roundToInt())

    SelectionHandle(
        anchor = Offset(first.left * s, first.bottom * s),
        lineHeight = first.height() * s,
        isStart = true,
    ) { finger ->
        val end = current.bounds.last()
        reselect(toPoint(finger), Point((end.right - 1f).roundToInt(), end.centerY().roundToInt()))
    }
    SelectionHandle(
        anchor = Offset(last.right * s, last.bottom * s),
        lineHeight = last.height() * s,
        isStart = false,
    ) { finger ->
        val start = current.bounds.first()
        reselect(Point((start.left + 1f).roundToInt(), start.centerY().roundToInt()), toPoint(finger))
    }

    val top = (selection.bounds.minOf { it.top } * s).roundToInt()
    val bottom = (selection.bounds.maxOf { it.bottom } * s).roundToInt()
    val centerX = ((selection.bounds.minOf { it.left } + selection.bounds.maxOf { it.right }) / 2f * s).roundToInt()
    val density = LocalDensity.current
    val gap = with(density) { 12.dp.roundToPx() }
    val below = with(density) { 34.dp.roundToPx() } // clear of the handles
    val edge = with(density) { 8.dp.roundToPx() }
    val minTop = with(density) { 96.dp.roundToPx() } // clear of the reader's top bar
    Popup(
        popupPositionProvider = object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                var y = anchorBounds.top + top - popupContentSize.height - gap
                if (y < minTop) y = anchorBounds.top + bottom + below
                val x = (anchorBounds.left + centerX - popupContentSize.width / 2)
                    .coerceIn(edge, (windowSize.width - popupContentSize.width - edge).coerceAtLeast(edge))
                return IntOffset(x, y.coerceIn(edge, (windowSize.height - popupContentSize.height - edge).coerceAtLeast(edge)))
            }
        },
    ) {
        Row(Modifier.clip(RoundedCornerShape(22.dp)).background(Color(0xF02C2C2E))) {
            SelectionAction.entries.forEach { action ->
                Text(
                    action.label,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable(role = Role.Button) { onAction(action) }.padding(horizontal = 13.dp, vertical = 11.dp),
                )
            }
        }
    }
}

/**
 * A selection handle: a stem down from the line's bottom corner with a round grip below it.
 * Dragging reports where the text under the finger is (half a line above the grip).
 */
@Composable
private fun SelectionHandle(anchor: Offset, lineHeight: Float, isStart: Boolean, onDrag: (Offset) -> Unit) {
    val density = LocalDensity.current
    val grip = with(density) { 14.dp.toPx() }
    val touch = with(density) { 44.dp.toPx() }
    val latestAnchor by rememberUpdatedState(anchor)
    val latestLine by rememberUpdatedState(lineHeight)
    Box(
        Modifier
            .offset { IntOffset((anchor.x - touch / 2).roundToInt(), (anchor.y - touch / 4).roundToInt()) }
            .size(with(density) { touch.toDp() })
            .semantics { contentDescription = if (isStart) "Selection start" else "Selection end" }
            .pointerInput(Unit) {
                var finger = Offset.Zero
                detectDragGestures(
                    onDragStart = { finger = latestAnchor - Offset(0f, latestLine / 2f) },
                    onDrag = { change, delta ->
                        change.consume()
                        finger += delta
                        onDrag(finger)
                    },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val x = touch / 2
            val y0 = touch / 4
            drawLine(HANDLE, Offset(x, y0 - lineHeight), Offset(x, y0 + grip * 0.4f), strokeWidth = 2.5f * density.density / 1.5f)
            drawCircle(HANDLE, radius = grip / 2, center = Offset(x + if (isStart) -grip * 0.35f else grip * 0.35f, y0 + grip * 0.6f))
        }
    }
}
