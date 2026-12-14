package app.folio.ui.components

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.navigation3.ui.LocalNavAnimatedContentScope

val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/**
 * The cover-to-book zoom. Put the same key on the cover in a grid and on the screen it opens:
 * the bounds grow from the cover to the full screen and shrink back on close, following a
 * predictive back swipe. Uses a gently damped spring so it settles like a physical object.
 */
@Composable
fun Modifier.sharedBook(
    key: String,
    resizeMode: SharedTransitionScope.ResizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
): Modifier {
    val scope = LocalSharedTransitionScope.current ?: return this
    val animatedScope = LocalNavAnimatedContentScope.current
    return with(scope) {
        this@sharedBook.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = animatedScope,
            // Solid from the first frame, like a real cover being lifted; only the side that is
            // leaving fades, so the two never show through each other.
            enter = EnterTransition.None,
            exit = fadeOut(tween(200)),
            boundsTransform = BookBoundsTransform,
            resizeMode = resizeMode,
        )
    }
}

private val BookBoundsTransform = BoundsTransform { _: Rect, _: Rect ->
    spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = Rect.VisibilityThreshold)
}

private val Rect.Companion.VisibilityThreshold: Rect get() = Rect(0.5f, 0.5f, 0.5f, 0.5f)
