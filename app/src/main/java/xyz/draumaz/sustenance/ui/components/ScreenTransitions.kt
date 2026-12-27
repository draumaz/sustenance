package xyz.draumaz.sustenance.ui.components

import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry

// Navigation seeks through these linear specs with the finger. Use the same timing for
// ordinary pops so finishing a swipe never switches to a different motion.
private const val BACK_MILLIS = 200
private const val FADE_MILLIS = 120

// A short overlap keeps the two screens legible at a partial swipe.
internal fun backEnter() = fadeIn(
    tween(FADE_MILLIS, delayMillis = BACK_MILLIS - FADE_MILLIS, easing = LinearEasing)
)

private fun direction(edge: Int?) = when (edge) {
    BackEventCompat.EDGE_LEFT -> 1
    BackEventCompat.EDGE_RIGHT -> -1
    else -> 0
}

internal fun backExit(edge: Int? = null): ExitTransition {
    val fade = fadeOut(tween<Float>(FADE_MILLIS, easing = LinearEasing))
    val sign = direction(edge)
    if (sign == 0) return fade
    return fade + slideOutHorizontally(tween(BACK_MILLIS, easing = LinearEasing)) {
        sign * it / 16
    }
}

// Camera and History sit outside the NavHost. Seek the same fade and travel directly.
internal fun Modifier.overlayBack(state: PredictiveBackState) = graphicsLayer {
    alpha = (1f - state.progress * BACK_MILLIS / FADE_MILLIS).coerceIn(0f, 1f)
    translationX = direction(state.edge) * size.width * state.progress / 16f
}

private const val OPEN_MILLIS = 400
private val emphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private fun <T> open() = tween<T>(OPEN_MILLIS, easing = emphasizedDecelerate)

/** A detail or goals screen grows in from the right as a card; it turns solid quickly so nothing shows through. */
val pushEnterCard: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    scaleIn(open(), initialScale = 0.86f) +
        slideInHorizontally(open()) { it / 4 } +
        fadeIn(tween(OPEN_MILLIS / 8, easing = LinearEasing))
}

/** The screen being covered shifts left and fades, leaving room for the incoming card. */
val pushExitUnder: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    slideOutHorizontally(open()) { -it / 8 } + fadeOut(open())
}

/** True when this transition is opening a screen that grows in as a card (a metric's detail, goals). */
fun AnimatedContentTransitionScope<NavBackStackEntry>.isOpeningCard(): Boolean =
    targetState.destination.route.let { it?.startsWith("detail/") == true || it == "goals" }

/** Only round an opening card. A departing screen stays flat throughout the swipe. */
@Composable
fun AnimatedVisibilityScope.ScreenCard(content: @Composable () -> Unit) {
    val corner by transition.animateDp(
        transitionSpec = { if (targetState == EnterExitState.Visible) open() else tween(0) },
        label = "cardCorner",
    ) { if (it == EnterExitState.PreEnter) 40.dp else 0.dp }
    Box(Modifier.graphicsLayer {
        shape = RoundedCornerShape(corner)
        clip = corner > 0.dp
    }) {
        content()
    }
}
