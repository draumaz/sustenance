package xyz.draumaz.sustenance.wear.ui

import android.text.format.DateUtils
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.LinearProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import xyz.draumaz.sustenance.wear.R
import xyz.draumaz.sustenance.wear.data.DashboardStore
import xyz.draumaz.sustenance.wear.data.WearDashboard
import xyz.draumaz.sustenance.wear.data.WearMetric
import xyz.draumaz.sustenance.wear.data.WearFast
import java.text.NumberFormat
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.delay

/** The phone widget's over-limit red, so "over" reads the same on both devices. */
private val OverLimit = Color(0xFFAB6161)

/** Mirrors the phone app's M3 Expressive motion tokens (`ExpressiveSprings`). */
private fun <T> defaultSpatial() = spring<T>(dampingRatio = 0.8f, stiffness = 380f)
private fun <T> defaultEffects() = spring<T>(dampingRatio = 1f, stiffness = 1600f)
private fun <T> fastEffects() = spring<T>(dampingRatio = 1f, stiffness = 3800f)

/**
 * A request to bring one metric's row into view. Identity matters: each tap is a new request.
 * [animate] is false on a cold start, where the rows have only just been composed: an animated
 * scroll then works from estimated item heights and stops short, so it jumps instead.
 */
class MetricFocus(val key: String, val animate: Boolean)

private sealed interface LoadState {
    data object Loading : LoadState
    data class Loaded(val dashboard: WearDashboard?) : LoadState
}

@Composable
fun DashboardScreen(focus: MetricFocus? = null, onFocusHandled: () -> Unit = {}) {
    val context = LocalContext.current
    val state by produceState<LoadState>(LoadState.Loading) {
        DashboardStore.observe(context).collect { value = LoadState.Loaded(it) }
    }

    val fast by produceState<WearFast?>(null) {
        DashboardStore.observeFast(context).collect { value = it }
    }

    // Nothing yet, or yesterday's snapshot: nudge the phone. Opening the app is the moment the
    // user wants current numbers, and the phone's own refresh may be up to 30 minutes away.
    val loaded = state as? LoadState.Loaded
    LaunchedEffect(loaded?.dashboard?.isToday, focus) {
        if (loaded != null && (loaded.dashboard?.isToday != true || focus?.key == "fasting")) {
            DashboardStore.requestRefresh(context)
        }
    }

    val listState = rememberTransformingLazyColumnState()
    // Waits for the snapshot, since the row doesn't exist until it loads. The header is item 0,
    // so a metric's item index is its position + 1; scrollToItem centres it on the round screen.
    val metricKeys = loaded?.dashboard?.metrics?.map { it.key }
    LaunchedEffect(focus, metricKeys) {
        if (focus == null || loaded == null) return@LaunchedEffect
        // The fasting row follows the metrics (or the single waiting-for-phone row).
        val index = if (focus.key == "fasting") metricKeys?.size ?: 1 else metricKeys?.indexOf(focus.key) ?: -1
        if (index >= 0) {
            if (focus.animate) {
                listState.animateScrollToItem(index + 1)
            } else {
                withFrameNanos { } // let the freshly loaded rows be measured first
                listState.scrollToItem(index + 1)
            }
        }
        onFocusHandled()
    }

    MaterialTheme {
        AppScaffold {
            ScreenScaffold(scrollState = listState) { contentPadding ->
                TransformingLazyColumn(
                    state = listState,
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item {
                        ListHeader { Text(stringResource(R.string.today)) }
                    }
                    when (val s = state) {
                        LoadState.Loading -> item { CircularProgressIndicator() }
                        is LoadState.Loaded -> {
                            val dashboard = s.dashboard
                            if (dashboard == null) {
                                item {
                                    Text(
                                        stringResource(R.string.waiting_for_phone),
                                        textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                    )
                                }
                            } else {
                                items(dashboard.current(), key = { it.key }) { MetricRow(it) }
                            }
                            item(key = "fasting") { FastingRow(fast) }
                            if (dashboard != null) item { UpdatedFooter(dashboard) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FastingRow(fast: WearFast?) {
    val clock = DateFormat.getTimeFormat(LocalContext.current)
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(Color(0xff093b3c), RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.fasting), style = MaterialTheme.typography.labelMedium)
        if (fast == null) {
            Text(stringResource(R.string.fasting_waiting), style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center)
            return@Column
        }
        val now by produceState(Instant.now(), fast) {
            while (true) {
                value = Instant.now()
                delay(60_000L - fast.elapsed(value).toMillis() % 60_000L)
            }
        }
        Text(fast.clock(now), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.fasting_since, clock.format(Date.from(fast.start))),
            style = MaterialTheme.typography.bodySmall)
        Text(
            if (now >= fast.goal) stringResource(R.string.fasting_reached)
            else stringResource(R.string.fasting_by, clock.format(Date.from(fast.goal))),
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xff98f5d6),
        )
    }
}

@Composable
private fun MetricRow(metric: WearMetric) {
    val accent = Color(metric.accent)
    val goal = metric.goal
    val displayText = if (metric.granted) metric.display else stringResource(R.string.no_access)
    val targetProgress = metric.progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = defaultSpatial(),
        label = "wear_metric_progress",
    )
    val animatedColor by animateColorAsState(
        targetValue = if (metric.isOverLimit) OverLimit else accent,
        animationSpec = defaultEffects(),
        label = "wear_metric_color",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(8.dp).background(accent, CircleShape))
            Spacer(Modifier.size(6.dp))
            Text(
                metric.title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AnimatedContent(
            targetState = displayText,
            transitionSpec = {
                (fadeIn(defaultEffects()) togetherWith fadeOut(fastEffects()))
                    .using(SizeTransform { _, _ -> defaultSpatial() })
            },
            label = "wear_metric_value",
        ) { current ->
            // Wear Material Text doesn't expose autoSize. Keep the full phone-provided
            // value, including the over-goal amount, on one line on small watches.
            val title = MaterialTheme.typography.titleMedium
            BasicText(
                text = current,
                style = title.copy(color = MaterialTheme.colorScheme.onSurface),
                autoSize = TextAutoSize.StepBased(1.sp, title.fontSize, 0.25.sp),
                maxLines = 1,
                softWrap = false,
            )
        }
        if (goal != null && goal > 0f) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth(),
                colors = ProgressIndicatorDefaults.colors(
                    indicatorColor = animatedColor,
                ),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.goal, formatGoal(goal), metric.unit),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UpdatedFooter(dashboard: WearDashboard) {
    val updatedMillis = dashboard.updatedAt.toEpochMilli()
    val now = System.currentTimeMillis()
    // DateUtils renders anything under a minute as "0 minutes ago".
    val label = if (now - updatedMillis < DateUtils.MINUTE_IN_MILLIS) {
        stringResource(R.string.updated_just_now)
    } else {
        val ago = remember(updatedMillis, now / DateUtils.MINUTE_IN_MILLIS) {
            DateUtils.getRelativeTimeSpanString(updatedMillis, now, DateUtils.MINUTE_IN_MILLIS).toString()
        }
        stringResource(R.string.updated, ago)
    }
    Text(
        label,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}

private fun formatGoal(goal: Float): String = NumberFormat.getIntegerInstance().format(goal.toLong())
