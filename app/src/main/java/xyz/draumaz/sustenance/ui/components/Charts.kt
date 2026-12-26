package xyz.draumaz.sustenance.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import xyz.draumaz.sustenance.data.SeriesPoint
import xyz.draumaz.sustenance.data.formatNumber
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import xyz.draumaz.sustenance.R

/**
 * Picks X-axis label indices that fit within [widthPx] without overlapping. Short daily series
 * (<= 7 points) keep every day; longer series (e.g. 90-day weight history) pick evenly spaced
 * indices including the first and last point so labels stay legible, dropping consecutive
 * duplicate labels (such as multiple weigh-ins on the same day).
 */
internal fun selectAxisLabelIndices(
    labels: List<String>,
    widthPx: Float,
    minSpacingPx: Float,
): List<Int> {
    if (labels.size <= 1) return labels.indices.toList()
    val raw = if (labels.size <= 7) {
        labels.indices.toList()
    } else {
        val maxLabels = if (minSpacingPx > 0f) {
            (floor(widthPx / minSpacingPx).toInt() + 1).coerceAtLeast(2)
        } else {
            labels.size
        }
        val count = minOf(labels.size, maxLabels)
        (0 until count).map { k ->
            ((k.toFloat() / (count - 1)) * labels.lastIndex).roundToInt()
        }.distinct()
    }
    // Drop consecutive duplicate labels (keeping the last index if a duplicate collides with it).
    val deduped = mutableListOf<Int>()
    for (idx in raw) {
        if (deduped.isNotEmpty() && labels[deduped.last()] == labels[idx]) {
            if (idx == labels.lastIndex) deduped[deduped.lastIndex] = idx
        } else {
            deduped += idx
        }
    }
    return deduped
}

/** Smooth-ish line chart with min/max guide labels for sampled metrics. */
@Composable
fun LineChart(
    points: List<SeriesPoint>,
    color: Color,
    modifier: Modifier = Modifier,
    unit: String? = null,
    goal: Float? = null,
    selectedIndex: Int? = null,
    onSelectedIndexChange: (Int?) -> Unit = {},
    formatValue: (Float) -> String = { formatNumber(ceil(it)) },
) {
    if (points.size < 2) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.chart_not_enough_data),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val selectedInk = MaterialTheme.colorScheme.onSurface
    val guideInk = MaterialTheme.colorScheme.onSurfaceVariant
    val values = points.map { it.value }
    val minVal = values.min()
    val maxVal = values.max()

    val min = (if (goal != null) minOf(minVal, goal) else minVal)
    val max = (if (goal != null) maxOf(maxVal, goal) else maxVal)

    val view = LocalView.current
    var lastHapticIndex by remember { mutableIntStateOf(-1) }

    LaunchedEffect(selectedIndex) {
        lastHapticIndex = selectedIndex ?: -1
    }

    Column(
        modifier
            .pointerInput(points) {
                detectTapGestures { onSelectedIndexChange(null) }
            }
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val width = constraints.maxWidth.toFloat()
            val height = constraints.maxHeight.toFloat()

            val density = LocalDensity.current
            val labelWidth = 42.dp
            val labelWidthPx = with(density) { labelWidth.toPx() }
            val chartWidth = width - labelWidthPx
            val stepX = chartWidth / (points.size - 1)
            val minSpacingPx = with(density) { 52.dp.toPx() }
            val labelIndices = selectAxisLabelIndices(points.map { it.label }, chartWidth, minSpacingPx)
            val range = (max - min).takeIf { it > 0f } ?: 1f

            val peakColor = Color(0xFFAB6161) // Red for peak
            val lowColor = Color(0xFF709E73)  // Green for low

            // Y-Axis Goal Label
            goal?.let { g ->
                val gy = height - (((g - min) / range) * height * 0.8f) - (height * 0.1f)
                Text(
                    // Formatted like the header's goal, so the two never disagree.
                    text = formatValue(g),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = color.copy(alpha = 0.8f),
                    modifier = Modifier.offset { IntOffset(0, (gy - 7.dp.toPx()).roundToInt()) }
                )
            }

            Canvas(
                Modifier
                    .fillMaxSize()
                    .padding(start = labelWidth)
                    .pointerInput(points) {
                        detectTapGestures { offset ->
                            val i = (offset.x / stepX).roundToInt()
                            if (i in points.indices) {
                                val p = points[i]
                                val py = size.height - (((p.value - min) / range) * size.height * 0.8f) - (size.height * 0.1f)
                                val dy = abs(offset.y - py)

                                // Only trigger if tap is within 48dp of the point vertically
                                if (dy < 48.dp.toPx()) {
                                    if (selectedIndex != i) {
                                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                        onSelectedIndexChange(i)
                                    } else {
                                        onSelectedIndexChange(null)
                                    }
                                } else {
                                    onSelectedIndexChange(null)
                                }
                            } else {
                                onSelectedIndexChange(null)
                            }
                        }
                    }
                    .pointerInput(points) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                val i = (offset.x / stepX).roundToInt().coerceIn(0, points.size - 1)
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                lastHapticIndex = i
                                onSelectedIndexChange(i)
                            },
                            onDrag = { change, _ ->
                                val i = (change.position.x / stepX).roundToInt().coerceIn(0, points.size - 1)
                                if (i != lastHapticIndex) {
                                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                    lastHapticIndex = i
                                    onSelectedIndexChange(i)
                                }
                                change.consume()
                            }
                        )
                    }
                    .pointerInput(points) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val i = (offset.x / stepX).roundToInt().coerceIn(0, points.size - 1)
                                if (i != lastHapticIndex) {
                                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                    lastHapticIndex = i
                                    onSelectedIndexChange(i)
                                }
                            },
                            onHorizontalDrag = { change, _ ->
                                val i = (change.position.x / stepX).roundToInt().coerceIn(0, points.size - 1)
                                if (i != lastHapticIndex) {
                                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                    lastHapticIndex = i
                                    onSelectedIndexChange(i)
                                }
                            }
                        )
                    }
            ) {
                val line = Path()
                val fill = Path()
                points.forEachIndexed { i, p ->
                    val x = i * stepX
                    val y = size.height - (((p.value - min) / range) * size.height * 0.8f) - (size.height * 0.1f)
                    if (i == 0) {
                        line.moveTo(x, y); fill.moveTo(x, size.height); fill.lineTo(x, y)
                    } else {
                        line.lineTo(x, y); fill.lineTo(x, y)
                    }
                }
                fill.lineTo(size.width, size.height); fill.close()
                drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.3f), Color.Transparent)))

                // Vertical dashed guides rising from each shown X-axis date mark to its point.
                val guideDash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)
                labelIndices.forEach { i ->
                    if (i == selectedIndex) return@forEach
                    val x = i * stepX
                    val y = size.height - (((points[i].value - min) / range) * size.height * 0.8f) - (size.height * 0.1f)
                    val guideColor = if (i == points.lastIndex) color.copy(alpha = 0.35f) else guideInk.copy(alpha = 0.25f)
                    drawLine(
                        color = guideColor,
                        start = Offset(x, size.height),
                        end = Offset(x, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = guideDash,
                    )
                }

                drawPath(line, color, style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round))

                // Goal line
                goal?.let { g ->
                    val gy = size.height - (((g - min) / range) * size.height * 0.8f) - (size.height * 0.1f)
                    drawLine(
                        color = color.copy(alpha = 0.4f),
                        start = Offset(0f, gy),
                        end = Offset(size.width, gy),
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f),
                    )
                }

                // Draw points for each day
                points.forEachIndexed { i, p ->
                    val x = i * stepX
                    val y = size.height - (((p.value - min) / range) * size.height * 0.8f) - (size.height * 0.1f)

                    val isPeak = p.value == max
                    val isLow = p.value == min
                    val isToday = (i == points.size - 1)

                    if (isToday) {
                        // Special highlighting for today already handled below
                    } else if (isPeak || isLow) {
                        val pointColor = if (isPeak) peakColor else lowColor
                        // Enhanced points for peak/low
                        drawCircle(
                            color = pointColor.copy(alpha = 0.15f),
                            radius = 10.dp.toPx(),
                            center = Offset(x, y)
                        )
                        drawCircle(
                            color = pointColor,
                            radius = 5.dp.toPx(),
                            center = Offset(x, y)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 2.5.dp.toPx(),
                            center = Offset(x, y)
                        )
                    } else {
                        // Standard small points for other days
                        drawCircle(
                            color = color.copy(alpha = 0.5f),
                            radius = 3.dp.toPx(),
                            center = Offset(x, y)
                        )
                    }
                }

                // Today/Last point highlight
                val lastIdx = points.size - 1
                val lp = points[lastIdx]
                val lx = lastIdx * stepX
                val ly = size.height - (((lp.value - min) / range) * size.height * 0.8f) - (size.height * 0.1f)

                drawCircle(
                    color = color.copy(alpha = 0.2f),
                    radius = 12.dp.toPx(),
                    center = Offset(lx, ly)
                )
                drawCircle(
                    color = color,
                    radius = 6.dp.toPx(),
                    center = Offset(lx, ly)
                )
                drawCircle(
                    color = Color.White,
                    radius = 3.dp.toPx(),
                    center = Offset(lx, ly)
                )

                // Selection highlight
                selectedIndex?.let { i ->
                    val x = i * stepX
                    val p = points[i]
                    val y = size.height - (((p.value - min) / range) * size.height * 0.8f) - (size.height * 0.1f)

                    drawLine(
                        color = selectedInk.copy(alpha = 0.6f),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 2.dp.toPx()
                    )
                    drawCircle(selectedInk, radius = 8.dp.toPx(), center = Offset(x, y))
                    drawCircle(color, radius = 6.dp.toPx(), center = Offset(x, y), style = Stroke(width = 3.dp.toPx()))
                }
            }

            selectedIndex?.let { i ->
                val p = points[i]
                val x = i * stepX + labelWidthPx
                val y = height - (((p.value - min) / range) * height * 0.8f) - (height * 0.1f)

                val popupWidthPx = with(density) { 110.dp.toPx() }
                val popupHeightPx = with(density) { 54.dp.toPx() }
                val marginPx = with(density) { 12.dp.toPx() }

                val isHigh = y < height / 2
                val yOffset = if (isHigh) {
                    (y + marginPx).roundToInt()
                } else {
                    (y - popupHeightPx - marginPx).roundToInt()
                }

                val animatedX by animateFloatAsState(
                    targetValue = x,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                    label = "popup_x"
                )
                val animatedY by animateFloatAsState(
                    targetValue = yOffset.toFloat(),
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                    label = "popup_y"
                )

                Popup(
                    alignment = Alignment.TopStart,
                    offset = IntOffset(
                        x = (animatedX - popupWidthPx / 2).roundToInt().coerceIn(0, (width - popupWidthPx).roundToInt()),
                        y = animatedY.roundToInt()
                    ),
                    properties = PopupProperties(clippingEnabled = false)
                ) {
                    this@Column.AnimatedVisibility(
                        visible = true,
                        enter = fadeIn() + scaleIn(initialScale = 0.85f, animationSpec = spring(Spring.DampingRatioLowBouncy)),
                        exit = fadeOut() + scaleOut(targetScale = 0.85f)
                    ) {
                        Surface(
                            modifier = Modifier.padding(4.dp),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shadowElevation = 6.dp,
                            tonalElevation = 4.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                val dateText = remember(p.time) {
                                    DateTimeFormatter.ofPattern("MMM d")
                                        .withZone(ZoneId.systemDefault())
                                        .format(p.time)
                                }
                                Text(
                                    text = if (p.label == dateText || p.label.contains('/')) dateText else "${p.label}, $dateText",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                                val formattedVal = formatValue(p.value)
                                Text(
                                    text = if (unit != null) "$formattedVal $unit" else formattedVal,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = (-0.5).sp
                                    ),
                                    color = color
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .padding(start = 42.dp)
                .height(24.dp)
        ) {
            val width = constraints.maxWidth.toFloat()
            val stepX = if (points.size > 1) width / (points.size - 1) else 0f

            // Background box for gestures
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(points) {
                        detectTapGestures { offset ->
                            val i = (offset.x / stepX).roundToInt().coerceIn(0, points.size - 1)
                            if (selectedIndex != i) {
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                onSelectedIndexChange(i)
                            } else {
                                onSelectedIndexChange(null)
                            }
                        }
                    }
                    .pointerInput(points) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                val i = (offset.x / stepX).roundToInt().coerceIn(0, points.size - 1)
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                lastHapticIndex = i
                                onSelectedIndexChange(i)
                            },
                            onDrag = { change, _ ->
                                val i = (change.position.x / stepX).roundToInt().coerceIn(0, points.size - 1)
                                if (i != lastHapticIndex) {
                                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                    lastHapticIndex = i
                                    onSelectedIndexChange(i)
                                }
                                change.consume()
                            }
                        )
                    }
                    .pointerInput(points) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val i = (offset.x / stepX).roundToInt().coerceIn(0, points.size - 1)
                                if (i != lastHapticIndex) {
                                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                    lastHapticIndex = i
                                    onSelectedIndexChange(i)
                                }
                            },
                            onHorizontalDrag = { change, _ ->
                                val i = (change.position.x / stepX).roundToInt().coerceIn(0, points.size - 1)
                                if (i != lastHapticIndex) {
                                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                    lastHapticIndex = i
                                    onSelectedIndexChange(i)
                                }
                            }
                        )
                    }
            )

            val minSpacingPx = with(LocalDensity.current) { 52.dp.toPx() }
            val labelIndices = selectAxisLabelIndices(points.map { it.label }, width, minSpacingPx)

            labelIndices.forEach { index ->
                val p = points[index]
                val isLast = index == points.size - 1
                val x = index * stepX
                val labelWidth = 48.dp

                Text(
                    text = p.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isLast) FontWeight.ExtraBold else FontWeight.Bold,
                    color = if (isLast) color else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (x - (labelWidth / 2).toPx()).roundToInt(),
                                y = 0
                            )
                        }
                        .width(labelWidth)
                )
            }
        }
    }
}
