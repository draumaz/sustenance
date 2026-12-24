package xyz.draumaz.sustenance.widget

import org.junit.Assert.assertEquals
import org.junit.Test

/** Checks the widget text-fitting maths independently of Paint's device metrics. */
class WidgetTextFitTest {

    private fun line(
        runWidthPx: Float,
        lineHeightPx: Float,
        horizontalGapPx: Float = 0f,
        verticalGapAfterPx: Float = 0f,
    ) = TextFitLineMetrics(runWidthPx, horizontalGapPx, lineHeightPx, verticalGapAfterPx)

    @Test
    fun keepsPreferredSizeWhenEverythingFits() {
        val scale = fitScaleFromMetrics(
            metrics = listOf(line(runWidthPx = 100f, lineHeightPx = 20f, horizontalGapPx = 10f)),
            availableWidthPx = 200f,
            availableHeightPx = 100f,
        )
        assertEquals(1f, scale, 1e-6f)
    }

    @Test
    fun shrinksByWidthIncludingFixedGaps() {
        // 200px of runs plus a 20px gap has 100px of room in a 120px box.
        val scale = fitScaleFromMetrics(
            metrics = listOf(line(runWidthPx = 200f, lineHeightPx = 20f, horizontalGapPx = 20f)),
            availableWidthPx = 120f,
            availableHeightPx = 100f,
        )
        assertEquals(0.5f, scale, 1e-6f)
    }

    @Test
    fun shrinksByHeightAcrossLinesIncludingVerticalGaps() {
        val scale = fitScaleFromMetrics(
            metrics = listOf(
                line(runWidthPx = 100f, lineHeightPx = 50f, verticalGapAfterPx = 10f),
                line(runWidthPx = 100f, lineHeightPx = 50f),
            ),
            availableWidthPx = 1000f,
            availableHeightPx = 70f,
        )
        assertEquals(0.6f, scale, 1e-6f)
    }

    @Test
    fun takesTheStrictestWidthAcrossLines() {
        val scale = fitScaleFromMetrics(
            metrics = listOf(
                line(runWidthPx = 100f, lineHeightPx = 10f),
                line(runWidthPx = 200f, lineHeightPx = 10f),
            ),
            availableWidthPx = 150f,
            availableHeightPx = 100f,
        )
        assertEquals(0.75f, scale, 1e-6f)
    }

    @Test
    fun infiniteHeightOnlyConstrainsWidth() {
        val scale = fitScaleFromMetrics(
            metrics = listOf(line(runWidthPx = 200f, lineHeightPx = 20f)),
            availableWidthPx = 150f,
            availableHeightPx = Float.POSITIVE_INFINITY,
        )
        assertEquals(0.75f, scale, 1e-6f)
    }

    @Test
    fun gapsThatConsumeTheBoxReturnZero() {
        assertEquals(
            0f,
            fitScaleFromMetrics(
                metrics = listOf(line(runWidthPx = 10f, lineHeightPx = 10f, horizontalGapPx = 20f)),
                availableWidthPx = 20f,
                availableHeightPx = 100f,
            ),
            0f,
        )
        assertEquals(
            0f,
            fitScaleFromMetrics(
                metrics = listOf(line(runWidthPx = 10f, lineHeightPx = 10f, verticalGapAfterPx = 20f)),
                availableWidthPx = 100f,
                availableHeightPx = 20f,
            ),
            0f,
        )
    }

    @Test
    fun unusableBudgetsKeepPreferredSize() {
        val metrics = listOf(line(runWidthPx = 100f, lineHeightPx = 20f))
        assertEquals(1f, fitScaleFromMetrics(metrics, 0f, 100f), 0f)
        assertEquals(1f, fitScaleFromMetrics(metrics, 100f, -1f), 0f)
        assertEquals(1f, fitScaleFromMetrics(metrics, Float.NaN, 100f), 0f)
        assertEquals(1f, fitScaleFromMetrics(emptyList(), 100f, 100f), 0f)
    }

    @Test
    fun fittedSpNeverGrowsAndKeepsAPositiveFloor() {
        assertEquals(11f, fittedSp(11f, 1f).value, 1e-6f)
        assertEquals(5.5f, fittedSp(11f, 0.5f).value, 1e-6f)
        assertEquals(0.5f, fittedSp(11f, 0f).value, 1e-6f)
        assertEquals(11f, fittedSp(11f, Float.NaN).value, 1e-6f)
    }
}
