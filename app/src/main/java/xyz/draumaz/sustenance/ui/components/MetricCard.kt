@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package xyz.draumaz.sustenance.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.MetricSummary
import xyz.draumaz.sustenance.ui.theme.contrast
import xyz.draumaz.sustenance.ui.theme.harmonizedAccent
import xyz.draumaz.sustenance.ui.theme.harmonizedWithMonet
import xyz.draumaz.sustenance.ui.theme.legibleAgainst
import kotlin.math.abs

/**
 * Default 0% baseline for body-weight goal progress when the user hasn't set an explicit
 * starting weight: the furthest sample on the starting side of [goal] in [history] — highest
 * weight when losing ([current] > [goal]), lowest weight when gaining ([current] < [goal]).
 */
internal fun defaultWeightBaseline(history: List<Float>, current: Float, goal: Float): Float? {
    if (history.isEmpty() || goal <= 0f) return null
    return when {
        current > goal -> history.maxOrNull()
        current < goal -> history.minOrNull()
        else -> current
    }
}

/**
 * Progress from [start] (0%) toward [goal] (100%) for body weight. Works symmetrically for
 * weight loss (start > goal) and weight gain (start < goal), clamping to [0, 1].
 */
internal fun weightGoalProgress(current: Float, goal: Float, start: Float?): Float {
    if (current <= 0f || goal <= 0f) return 0f
    if (abs(current - goal) < 0.05f) return 1f
    val baseline = start?.takeIf { it > 0f } ?: return 0f
    val totalDelta = baseline - goal
    if (abs(totalDelta) < 0.05f) return 0f
    return ((baseline - current) / totalDelta).coerceIn(0f, 1f)
}

@Composable
fun MetricCard(
    summary: MetricSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    /** Its detail is open in the pane beside the dashboard (two-pane layouts only). */
    selected: Boolean = false,
) {
    val view = LocalView.current
    val accent = summary.metric.harmonizedAccent()
    val overFill = Color(0xFFAB6161).harmonizedWithMonet()
    val today = summary.spark.lastOrNull() ?: 0f
    val goal = summary.goal
    val locked = !summary.granted

    val isWeight = summary.metric == Metric.WEIGHT
    val showProgress = goal != null && !locked && (!isWeight || (goal > 0f && summary.hasData))
    val progress = if (showProgress) {
        when {
            // Weight approaches its target from the starting weight (0%) to the goal (100%),
            // working for both loss and gain without flipping red while above target.
            isWeight && today > 0f && goal > 0f -> weightGoalProgress(today, goal, summary.goalStart)
            goal > 0f -> (today / goal).coerceIn(0f, 1f)
            else -> 0f
        }
    } else 0f

    val isOver = showProgress && !isWeight && today > goal

    val targetProgress = if (showProgress && (progress > 0.01f || isOver)) {
        if (isOver) 1f else progress
    } else 0f

    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = ExpressiveSprings.defaultSpatial(),
        label = "card_progress_morph"
    )

    ProgressTile(
        title = summary.titleOverride ?: summary.metric.title(),
        value = if (locked) stringResource(R.string.locked) else summary.value,
        icon = if (locked) Icons.Rounded.Lock else summary.metric.icon,
        shapeKey = summary.metric.name,
        accent = accent,
        fill = if (isOver && !summary.metric.moreIsBetter) overFill else accent,
        progress = { animatedProgress },
        container = containerColor,
        selected = selected,
        modifier = modifier.metricFlyIn(summary.metric, TileShape),
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        },
    )
}

private val TileShape = RoundedCornerShape(18.dp)

@Composable
internal fun ProgressTile(
    title: String,
    value: String,
    icon: ImageVector,
    shapeKey: String,
    accent: Color,
    fill: Color,
    progress: () -> Float,
    container: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val wash = remember(fill, ink, container) { fill.legibleAgainst(ink, container) }
    val badgeInk = if (contrast(accent, Color.Black) >= 4.5f) Color.Black else Color.White
    val badge = ExpressiveShapes.forKey(shapeKey).toShape()
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = TileShape,
        color = container,
        contentColor = ink,
        border = selectionBorder(selected),
    ) {
        Row(
            Modifier.drawBehind {
                val width = size.width * progress().coerceIn(0f, 1f)
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                drawRect(wash, Offset(left, 0f), Size(width, size.height))
            }.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(30.dp).background(accent, badge),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(17.dp), tint = badgeInk)
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
                AnimatedContent(
                    targetState = value,
                    transitionSpec = {
                        (fadeIn(ExpressiveSprings.defaultEffects()) togetherWith
                            fadeOut(ExpressiveSprings.fastEffects()))
                            .using(SizeTransform { _, _ -> ExpressiveSprings.defaultSpatial() })
                    },
                    label = "tile_value"
                ) { current ->
                    // Size each animated value against the space left after the badge. A
                    // fixed 12sp floor can push the over-goal amount onto a second line.
                    val label = MaterialTheme.typography.labelLarge
                    Text(
                        text = current,
                        style = label.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            fontFeatureSettings = "tnum",
                            lineHeight = (label.fontSize.value + 4).sp,
                        ),
                        autoSize = TextAutoSize.StepBased(1.sp, label.fontSize, 0.25.sp),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

// Detail headlines can grow to another line once they reach their minimum size.
@Composable
internal fun FittedValue(value: String, style: TextStyle, minimumSp: Int) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val width = constraints.maxWidth
        val fitted = remember(value, style, width, measurer, minimumSp) {
            (style.fontSize.value.toInt() downTo minimumSp).firstOrNull { size ->
                measurer.measure(value, style.copy(fontSize = size.sp), softWrap = false).size.width <= width
            } ?: minimumSp
        }
        Text(value, style = style.copy(fontSize = fitted.sp, lineHeight = (fitted + 4).sp))
    }
}
