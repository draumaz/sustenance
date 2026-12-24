package xyz.draumaz.sustenance.widget

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Measured text fitting for Glance widgets. Glance's Text has no autosize, so widget text was
 * sized from a few fixed heuristics and long values or a large system font scale could ellipsize.
 * These helpers measure the actual strings at their preferred sp sizes and return a shared scale
 * that fits the available box.
 */
internal enum class TextFitWeight { Normal, Medium, Bold }

internal data class TextFitRun(
    val text: String,
    val preferredSp: Float,
    val weight: TextFitWeight = TextFitWeight.Bold,
    /** Fixed horizontal gap after this run, in dp; not scaled with the font. */
    val gapAfterDp: Float = 0f,
    /** Reserve at least a color-emoji glyph width even if Paint under-measures it. */
    val emoji: Boolean = false,
)

internal data class TextFitLine(
    val runs: List<TextFitRun>,
    /** Fixed vertical gap after this line, in dp; not scaled with the font. */
    val gapAfterDp: Float = 0f,
)

/** Pixel budgets for one line, after the safety margin has been folded into the measurements. */
internal data class TextFitLineMetrics(
    val runWidthPx: Float,
    val horizontalGapPx: Float,
    val lineHeightPx: Float,
    val verticalGapAfterPx: Float = 0f,
)

private const val WIDTH_SAFETY = 1.06f
private const val HEIGHT_SAFETY = 1.08f
private const val EMOJI_MIN_FACTOR = 1.25f
private const val MIN_FIT_SP = 0.5f

internal fun fittedSp(preferredSp: Float, scale: Float): TextUnit {
    val scaled = preferredSp * scale
    val safe = if (scaled.isFinite()) scaled.coerceAtLeast(MIN_FIT_SP)
               else preferredSp.coerceAtLeast(MIN_FIT_SP)
    return safe.sp
}

/**
 * Solves how much all measured runs must shrink so they fit [availableWidthPx] and
 * [availableHeightPx]. Each line's width constraint includes its fixed horizontal gaps; the
 * height constraint includes every line's height plus fixed vertical gaps. Never grows past 1.
 * Returns 1 when the budgets are unusable (e.g. a preview without a measured size), and 0 when
 * fixed gaps alone consume the box.
 */
internal fun fitScaleFromMetrics(
    metrics: List<TextFitLineMetrics>,
    availableWidthPx: Float,
    availableHeightPx: Float,
): Float {
    if (metrics.isEmpty()) return 1f
    if (!(availableWidthPx > 0f) || !(availableHeightPx > 0f)) return 1f

    var widthScale = 1f
    var totalLineHeightPx = 0f
    var totalVerticalGapPx = 0f
    for (line in metrics) {
        if (!line.runWidthPx.isFinite() || !line.horizontalGapPx.isFinite() ||
            !line.lineHeightPx.isFinite() || !line.verticalGapAfterPx.isFinite() ||
            line.runWidthPx < 0f || line.horizontalGapPx < 0f ||
            line.lineHeightPx < 0f || line.verticalGapAfterPx < 0f
        ) return 1f

        if (line.runWidthPx > 0f) {
            val roomPx = availableWidthPx - line.horizontalGapPx
            if (roomPx <= 0f) return 0f
            widthScale = minOf(widthScale, roomPx / line.runWidthPx)
        }
        totalLineHeightPx += line.lineHeightPx
        totalVerticalGapPx += line.verticalGapAfterPx
    }
    if (!(totalLineHeightPx > 0f) || !totalLineHeightPx.isFinite()) return 1f

    val roomHeightPx = availableHeightPx - totalVerticalGapPx
    if (roomHeightPx <= 0f) return 0f
    val heightScale = roomHeightPx / totalLineHeightPx
    val scale = minOf(1f, widthScale, heightScale)
    return if (scale.isFinite() && scale >= 0f) scale else 1f
}

/**
 * Measures [lines] at their preferred sp and returns the shared scale that makes them fit
 * [availableWidthDp] x [availableHeightDp]. Pass `Float.POSITIVE_INFINITY` for a height (or
 * width) that should not constrain.
 */
internal fun fitScale(
    context: Context,
    lines: List<TextFitLine>,
    availableWidthDp: Float,
    availableHeightDp: Float = Float.POSITIVE_INFINITY,
): Float {
    if (lines.isEmpty()) return 1f
    val density = context.resources.displayMetrics.density
    if (!(density > 0f) || !density.isFinite()) return 1f

    val widthPx = availableWidthDp * density
    val heightPx = if (availableHeightDp == Float.POSITIVE_INFINITY) Float.POSITIVE_INFINITY
                   else availableHeightDp * density
    if (!(widthPx > 0f) || !(heightPx > 0f)) return 1f

    val metrics = lines.map { line ->
        var runWidthPx = 0f
        var horizontalGapPx = 0f
        var lineHeightPx = 0f
        for (run in line.runs) {
            runWidthPx += measureRunWidthPx(context, run)
            horizontalGapPx += run.gapAfterDp * density
            lineHeightPx = maxOf(lineHeightPx, measureRunHeightPx(context, run))
        }
        TextFitLineMetrics(
            runWidthPx = runWidthPx,
            horizontalGapPx = horizontalGapPx,
            lineHeightPx = lineHeightPx,
            verticalGapAfterPx = line.gapAfterDp * density,
        )
    }
    return fitScaleFromMetrics(metrics, widthPx, heightPx)
}

private fun spToPx(context: Context, sp: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)

private fun fitPaint(weight: TextFitWeight): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = when (weight) {
        TextFitWeight.Normal -> Typeface.DEFAULT
        TextFitWeight.Medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        TextFitWeight.Bold -> Typeface.DEFAULT_BOLD
    }
}

private fun measureRunWidthPx(context: Context, run: TextFitRun): Float {
    if (run.text.isEmpty()) return 0f
    val textSizePx = spToPx(context, run.preferredSp)
    if (!(textSizePx > 0f) || !textSizePx.isFinite()) return 0f
    val paint = fitPaint(run.weight).apply { textSize = textSizePx }
    val measured = paint.measureText(run.text).let { if (it.isFinite() && it > 0f) it else 0f }
    val floor = if (run.emoji) textSizePx * EMOJI_MIN_FACTOR else 0f
    return maxOf(measured, floor) * WIDTH_SAFETY
}

private fun measureRunHeightPx(context: Context, run: TextFitRun): Float {
    if (run.text.isEmpty()) return 0f
    val textSizePx = spToPx(context, run.preferredSp)
    if (!(textSizePx > 0f) || !textSizePx.isFinite()) return 0f
    val paint = fitPaint(run.weight).apply { textSize = textSizePx }
    val metrics = paint.fontMetrics
    val fontHeight = metrics.bottom - metrics.top
    val height = if (fontHeight.isFinite() && fontHeight > 0f) {
        maxOf(fontHeight, textSizePx * 1.3f)
    } else {
        textSizePx * 1.35f
    }
    return height * HEIGHT_SAFETY
}
