@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package xyz.draumaz.sustenance.ui.components

import androidx.compose.material3.toShape

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.MetricSummary
import xyz.draumaz.sustenance.ui.theme.harmonizedAccent
import xyz.draumaz.sustenance.ui.theme.harmonizedWithMonet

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
            // Weight approaches its target from either direction (losing or gaining), filling to
            // 100% as current weight reaches the goal without flipping red while above target.
            isWeight && today > 0f && goal > 0f -> (minOf(today, goal) / maxOf(today, goal)).coerceIn(0f, 1f)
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
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "card_progress_morph"
    )

    val fillColor = when {
        isOver -> if (summary.metric.moreIsBetter) accent else overFill
        else -> accent
    }

    Surface(
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        },
        modifier = modifier.metricFlyIn(summary.metric, RoundedCornerShape(18.dp)).height(48.dp).fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = selectionBorder(selected),
    ) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))) {
            if (showProgress && animatedProgress > 0.001f) {
                Box(
                    Modifier
                        .fillMaxWidth(animatedProgress.coerceIn(0.01f, 1f))
                        .fillMaxHeight()
                        .background(fillColor)
                )
            }
            MetricItemContent(
                summary = summary, 
                isCompact = true, 
                hasFill = showProgress && (animatedProgress > 0.05f || isOver)
            )
        }
    }
}

@Composable
fun MetricItemContent(
    summary: MetricSummary,
    modifier: Modifier = Modifier,
    isCompact: Boolean = false,
    hasFill: Boolean = false
) {
    val accent = summary.metric.harmonizedAccent()
    val locked = !summary.granted

    val textShadow = Shadow(
        color = Color.Black.copy(alpha = 0.75f),
        offset = Offset(0f, 2f),
        blurRadius = 8f
    )

    Row(
        modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val iconShape = ExpressiveShapes.forKey(summary.metric.name).toShape()
        Box(
            Modifier
                .size(if (isCompact) 28.dp else 38.dp)
                .clip(iconShape)
                .background(if (hasFill) Color.Black.copy(alpha = 0.25f) else accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (locked) Icons.Rounded.Lock else summary.metric.icon,
                contentDescription = null,
                tint = if (hasFill) Color.White else accent,
                modifier = Modifier.size(if (isCompact) 15.dp else 20.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        val textColor = if (hasFill) Color.White else MaterialTheme.colorScheme.onSurface
        val titleColor = if (hasFill) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = summary.titleOverride ?: summary.metric.title(),
                style = if (hasFill) {
                    MaterialTheme.typography.labelSmall.copy(shadow = textShadow, lineHeight = 13.sp)
                } else {
                    MaterialTheme.typography.labelSmall.copy(lineHeight = 13.sp)
                },
                fontWeight = FontWeight.Medium,
                color = titleColor,
                maxLines = 1,
                modifier = Modifier.padding(top = 1.dp)
            )

            val baseStyle = MaterialTheme.typography.bodyLarge

            val displayValue = if (locked) stringResource(R.string.locked) else summary.value

            AnimatedContent(
                targetState = displayValue,
                transitionSpec = {
                    (fadeIn(animationSpec = tween(220)) + scaleIn(initialScale = 0.96f))
                        .togetherWith(fadeOut(animationSpec = tween(160)) + scaleOut(targetScale = 1.04f))
                        .using(SizeTransform(clip = false))
                },
                label = "metric_value_morph"
            ) { valueText ->
                // Each value shrinks to fit on its own: with one shared style, a long outgoing
                // value overflowing mid-transition would leave the shorter new one shrunk too.
                var textStyle by remember(valueText, hasFill, textColor, baseStyle) {
                    mutableStateOf(baseStyle.copy(
                        fontSize = if (isCompact) 13.sp else 16.sp,
                        lineHeight = if (isCompact) 15.sp else 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.5).sp,
                        color = textColor,
                        shadow = if (hasFill) textShadow else null
                    ))
                }
                Text(
                    text = valueText,
                    style = textStyle,
                    maxLines = 1,
                    softWrap = false,
                    onTextLayout = { textLayoutResult ->
                        if (textLayoutResult.hasVisualOverflow) {
                            textStyle = textStyle.copy(fontSize = textStyle.fontSize * 0.9f)
                        }
                    }
                )
            }
        }
    }
}
