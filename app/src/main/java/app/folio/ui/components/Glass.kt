package app.folio.ui.components

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import app.folio.ui.theme.Folio
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect

/**
 * Frosted glass: blur whatever is behind (marked with `hazeSource(hazeState)`) and a thin rim
 * where light catches the edge. No elevation shadow: it would show through the translucent fill
 * as a grey cast.
 */
@Composable
fun Modifier.glass(hazeState: HazeState, shape: Shape): Modifier =
    this
        .clip(shape)
        .hazeBlur(input = HazeInput.Backdrop(hazeState), style = glassStyle(Folio.colors.background))
        .border(0.5.dp, Folio.colors.label.copy(alpha = 0.10f), shape)

/**
 * A light, airy material: strong blur, the page colour laid over it at about 70%, a touch of grain.
 * Below Android 12 (no blur) the tint is near-opaque so text stays readable.
 */
private fun glassStyle(base: Color): HazeBlurStyle = HazeBlurStyle.then {
    blurRadius(28.dp)
    backgroundColor(base)
    colorEffects(listOf(HazeColorEffect.tint(base.copy(alpha = 0.68f))))
    fallbackColorEffect(HazeColorEffect.tint(base.copy(alpha = 0.94f)))
    noiseFactor(0.04f)
}
