package app.folio.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.folio.ui.theme.Folio
import coil3.compose.AsyncImage
import java.io.File
import kotlinx.coroutines.flow.distinctUntilChanged

/** The banner's height below the status bar. With the status bar, about a third of a phone screen. */
val BANNER_HEIGHT: Dp = 260.dp

/**
 * What sits under the status bar at the top of Home, so the tab screen can adapt:
 * @param photoUnderBar the photo itself (not its faded end) is behind the clock: use light icons.
 * @param bannerUnderBar any part of the banner is: hide the strip that normally fades content under the clock.
 */
data class HomeTop(val photoUnderBar: Boolean = false, val bannerUnderBar: Boolean = false)

/**
 * The photo at the top of Home, like a profile banner. It runs from behind the status bar down to
 * just above the first heading, and fades into the page colour over its lower half, so it blends
 * into Light and Dark alike. [title] (the "Home" title and its menu) sits on the faded part,
 * where it stays readable whatever the photo.
 */
@Composable
fun HomeBanner(path: String, listState: LazyListState, title: @Composable () -> Unit) {
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val page = Folio.colors.background
    Box(
        Modifier
            .fillMaxWidth()
            .height(statusBar + BANNER_HEIGHT)
            .clipToBounds(),
    ) {
        AsyncImage(
            model = File(path),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // The photo drifts at half the scroll speed as Home moves up. Read here, in the
                    // draw phase, so scrolling doesn't recompose the banner.
                    translationY = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset * 0.5f else 0f
                },
        )
        // A soft shade behind the clock and battery, so light status icons read on bright photos.
        Box(
            Modifier
                .fillMaxWidth()
                .height(statusBar + 56.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent))),
        )
        // Fade into the page. Eased stops rather than a straight ramp, so there's no visible band.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to page.copy(alpha = 0f),
                        0.38f to page.copy(alpha = 0f),
                        0.55f to page.copy(alpha = 0.28f),
                        0.70f to page.copy(alpha = 0.72f),
                        0.82f to page.copy(alpha = 0.94f),
                        1f to page,
                    ),
                ),
        )
        // The title brings its own status-bar padding; here it sits at the bottom instead.
        Box(Modifier.align(Alignment.BottomStart).consumeWindowInsets(WindowInsets.statusBars)) { title() }
    }
}

/** Reports [HomeTop] as Home scrolls, only when it changes. */
@Composable
fun ReportHomeTop(listState: LazyListState, hasBanner: Boolean, onChange: (HomeTop) -> Unit) {
    val density = LocalDensity.current
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    val bannerPx = with(density) { BANNER_HEIGHT.roundToPx() } + statusBarPx
    val report by rememberUpdatedState(onChange)
    LaunchedEffect(listState, hasBanner, bannerPx, statusBarPx) {
        snapshotFlow {
            if (!hasBanner || listState.firstVisibleItemIndex != 0) {
                HomeTop()
            } else {
                val offset = listState.firstVisibleItemScrollOffset
                HomeTop(
                    // The fade is mostly page colour from about halfway down.
                    photoUnderBar = offset < bannerPx * 0.45f,
                    bannerUnderBar = offset < bannerPx - statusBarPx,
                )
            }
        }.distinctUntilChanged().collect { report(it) }
    }
}
