package app.folio.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import kotlin.math.min

/**
 * The layout is designed for a phone about [DESIGN_WIDTH_DP] wide, the width most phones report
 * at their default display size. On a phone that reports more (a big phone, or the display size
 * turned down) fixed sizes would leave everything small with empty space around it, so the whole
 * interface is scaled up to fill the width, up to [MAX_SCALE].
 *
 * The phone's font-size setting still applies on top. Tablets and unfolded foldables (shortest
 * side 600dp or more) are not scaled: their screens get more columns instead.
 */
const val DESIGN_WIDTH_DP = 411f
const val MAX_SCALE = 1.4f
private const val TABLET_SHORTEST_SIDE_DP = 600f

/** How much to scale the layout for a window whose shortest side is [shortestSideDp]. */
fun layoutScale(shortestSideDp: Float): Float =
    if (shortestSideDp >= TABLET_SHORTEST_SIDE_DP) 1f
    else (shortestSideDp / DESIGN_WIDTH_DP).coerceIn(1f, MAX_SCALE)

/** The scale [AdaptiveScale] applied, for code that sizes things outside Compose (the reader's text). */
val LocalLayoutScale = staticCompositionLocalOf { 1f }

@Composable
fun AdaptiveScale(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val size = LocalWindowInfo.current.containerSize
    // Shortest side, so a phone keeps the same scale when it is turned sideways.
    val shortestDp = min(size.width, size.height) / density.density
    val scale = if (shortestDp > 0f) layoutScale(shortestDp) else 1f
    CompositionLocalProvider(
        LocalDensity provides Density(density.density * scale, density.fontScale),
        LocalLayoutScale provides scale,
        content = content,
    )
}
