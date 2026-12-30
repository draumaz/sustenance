package xyz.draumaz.sustenance.ui.components

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.navigation.NavBackStackEntry
import xyz.draumaz.sustenance.data.Metric

/*
 * Opening a metric on a phone: the tapped tile flies open into its detail, the way a Wear OS
 * tile cell expands into the watch app it launches. The tile and the detail share bounds, so
 * the tile's rectangle grows to fill the screen while its contents crossfade into the detail's,
 * while back uses the same fade as other pages. Split layouts show the detail in a pane
 * beside the list instead, so they leave these locals unset and nothing is shared.
 */

/** The layout tiles and details share bounds in, or null where nothing flies (split panes). */
val LocalFlyInScope = compositionLocalOf<SharedTransitionScope?> { null }

/** The NavHost destination's own transition, which the shared bounds animate alongside. */
val LocalFlyInDestination = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * The list a tile lives on, or for a detail the list it was opened from. It's part of the
 * shared key so a tile only ever matches its own detail: Today and Insights both show the
 * energy and macro tiles, and with one key per metric, switching tabs tried to fly each tile
 * to its twin on the other tab, cut short by the quick tab crossfade.
 */
val LocalFlyInOrigin = compositionLocalOf { "" }

private const val FLY_OPEN_MILLIS = 450
private const val FADE_OUT_MILLIS = 110
private const val FADE_IN_DELAY_MILLIS = 90
private const val FADE_IN_MILLIS = 200

/** Emphasized: quick off the mark, a long, soft landing, like the watch's launch. */
private val emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
internal fun <T> flyOpen() = tween<T>(FLY_OPEN_MILLIS, easing = emphasized)
internal fun flyFadeIn() = tween<Float>(FADE_IN_MILLIS, delayMillis = FADE_IN_DELAY_MILLIS, easing = LinearEasing)
private val flyBounds = BoundsTransform { _, _ -> flyOpen() }

/**
 * Tags a metric tile, or the detail it opens into, as one shape that flies between them.
 * [shape] clips it in flight: the tile's own corners, which the growing detail keeps until it
 * lands. A no-op where [LocalFlyInScope] is unset.
 */
@Composable
fun Modifier.metricFlyIn(metric: Metric, shape: Shape, isDetail: Boolean = false): Modifier {
    val shared = LocalFlyInScope.current ?: return this
    val destination = LocalFlyInDestination.current ?: return this
    // Break the match on the detail side before the returning list can start a reverse
    // bounds animation. The outgoing tile still needs its match on forward navigation.
    if (isDetail && destination.transition.targetState == EnterExitState.PostExit) return this
    val origin = LocalFlyInOrigin.current
    return with(shared) {
        this@metricFlyIn.sharedBounds(
            sharedContentState = rememberSharedContentState("metric_${origin}_${metric.key}"),
            animatedVisibilityScope = destination,
            // Fade through rather than crossfade: what's leaving is gone in the first stretch,
            // and what's arriving comes in once the bounds are well under way, so a tile's text
            // is never seen blown up to the screen's width, nor the detail squeezed into a tile.
            enter = fadeIn(flyFadeIn()),
            exit = fadeOut(tween(FADE_OUT_MILLIS, easing = LinearEasing)),
            boundsTransform = flyBounds,
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

private fun NavBackStackEntry.isMetricDetail() = destination.route?.startsWith("detail/") == true

/** True when this transition opens a metric's detail from a list. */
fun AnimatedContentTransitionScope<NavBackStackEntry>.isOpeningMetric(): Boolean =
    targetState.isMetricDetail()

// The shared bounds do the moving while the list recedes behind the opening detail.
fun flyDetailEnter(): EnterTransition = fadeIn(flyOpen())
fun flyListExit(): ExitTransition = fadeOut(flyOpen()) + scaleOut(flyOpen(), targetScale = 0.94f)
