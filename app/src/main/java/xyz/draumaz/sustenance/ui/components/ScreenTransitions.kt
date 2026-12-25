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
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry

/*
 * Card-style screen transitions for the NavHost.
 *
 * Pop: the leaving screen shrinks into a rounded card and slides right. Push (opening goals, or
 * a metric's detail on a split layout) is the same motion in reverse: the new screen grows in
 * from the right as a card and squares off, while the screen underneath shifts left. On phones a
 * metric's detail flies open out of its tile instead (MetricFlyIn.kt).
 *
 * Pop transitions Navigation Compose seeks these with the predictive back
 * gesture, so the leaving screen shrinks into a rounded card and slides right while the
 * screen underneath comes in, then finishes or springs back on release.
 *
 * Linear tweens, because the gesture seeks through them by progress and a spring would be
 * almost finished a third of the way in. The leaving screen stays opaque until the last
 * stretch so the two screens don't blur together.
 */

// Short on purpose. NavHost finishes a committed gesture by playing out the rest of these
// specs at their own speed (it doesn't take a finishing spec), so a quick flick released early
// plays nearly the whole duration. The length doesn't change how the screen tracks the finger,
// since the gesture seeks by fraction.
private const val BACK_MILLIS = 220

private val backFloat = tween<Float>(BACK_MILLIS, easing = LinearEasing)
private val backOffset = tween<IntOffset>(BACK_MILLIS, easing = LinearEasing)
private val backFade = keyframes<Float> {
    durationMillis = BACK_MILLIS
    1f at BACK_MILLIS * 3 / 4 using LinearEasing
}

val popEnterBack: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    slideInHorizontally(backOffset) { -it / 8 } + fadeIn(backFloat)
}

val popExitBack: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    scaleOut(backFloat, targetScale = 0.86f) +
        slideOutHorizontally(backOffset) { it / 4 } +
        fadeOut(backFade)
}

// Top-level tabs share a plane. Keep Today stationary and let the departing tab
// fade with a little motion away from the touched edge. Linear timing keeps a
// partially completed gesture reversible without a separate progress collector.
private const val TAB_MILLIS = 200

// A short overlap avoids a blank frame when the finger pauses halfway, while
// keeping the two sets of headings and numbers from competing for the full swipe.
private const val TAB_FADE_MILLIS = 120

internal fun homeEnter() = fadeIn(
    tween(TAB_FADE_MILLIS, delayMillis = TAB_MILLIS - TAB_FADE_MILLIS, easing = LinearEasing)
)

internal fun homeExit(edge: Int? = null): ExitTransition {
    val fade = fadeOut(tween<Float>(TAB_FADE_MILLIS, easing = LinearEasing))
    val direction = when (edge) {
        BackEventCompat.EDGE_LEFT -> 1
        BackEventCompat.EDGE_RIGHT -> -1
        else -> return fade
    }
    return fade + slideOutHorizontally(tween(TAB_MILLIS, easing = LinearEasing)) {
        direction * it / 16
    }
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

/** The screen being covered shifts left and fades, mirroring how it comes back on pop. */
val pushExitUnder: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    slideOutHorizontally(open()) { -it / 8 } + fadeOut(open())
}

/** True when this transition is opening a screen that grows in as a card (a metric's detail, goals). */
fun AnimatedContentTransitionScope<NavBackStackEntry>.isOpeningCard(): Boolean =
    targetState.destination.route.let { it?.startsWith("detail/") == true || it == "goals" }

/**
 * Rounds the screen's corners while it's a card: as it leaves on pop, and as it grows in on
 * push, squaring off over the opening animation.
 */
@Composable
fun AnimatedVisibilityScope.ScreenCard(content: @Composable () -> Unit) {
    val corner by transition.animateDp(
        transitionSpec = {
            if (targetState == EnterExitState.Visible) open()
            else tween(BACK_MILLIS / 4, easing = LinearEasing)
        },
        label = "cardCorner",
    ) { if (it == EnterExitState.Visible) 0.dp else 40.dp }
    Box(Modifier.graphicsLayer {
        shape = RoundedCornerShape(corner)
        clip = corner > 0.dp
    }) {
        content()
    }
}
