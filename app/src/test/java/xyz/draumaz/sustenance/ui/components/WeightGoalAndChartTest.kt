package xyz.draumaz.sustenance.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightGoalAndChartTest {

    @Test
    fun weightLossProgressFillsFromStartToGoal() {
        assertEquals(0f, weightGoalProgress(current = 200f, goal = 180f, start = 200f), 0.001f)
        assertEquals(0.5f, weightGoalProgress(current = 190f, goal = 180f, start = 200f), 0.001f)
        assertEquals(1f, weightGoalProgress(current = 180f, goal = 180f, start = 200f), 0.001f)
        // Clamped past goal and behind start.
        assertEquals(1f, weightGoalProgress(current = 175f, goal = 180f, start = 200f), 0.001f)
        assertEquals(0f, weightGoalProgress(current = 205f, goal = 180f, start = 200f), 0.001f)
    }

    @Test
    fun weightGainProgressFillsFromStartToGoal() {
        assertEquals(0f, weightGoalProgress(current = 140f, goal = 160f, start = 140f), 0.001f)
        assertEquals(0.5f, weightGoalProgress(current = 150f, goal = 160f, start = 140f), 0.001f)
        assertEquals(1f, weightGoalProgress(current = 160f, goal = 160f, start = 140f), 0.001f)
        // Clamped past goal and behind start.
        assertEquals(1f, weightGoalProgress(current = 165f, goal = 160f, start = 140f), 0.001f)
        assertEquals(0f, weightGoalProgress(current = 135f, goal = 160f, start = 140f), 0.001f)
    }

    @Test
    fun handlesMissingBaselineAndEqualStartGoal() {
        assertEquals(1f, weightGoalProgress(current = 180f, goal = 180f, start = 180f), 0.001f)
        assertEquals(0f, weightGoalProgress(current = 182f, goal = 180f, start = 180f), 0.001f)
        assertEquals(0f, weightGoalProgress(current = 190f, goal = 180f, start = null), 0.001f)
        assertEquals(0f, weightGoalProgress(current = 190f, goal = 180f, start = 0f), 0.001f)
        assertEquals(1f, weightGoalProgress(current = 180f, goal = 180f, start = null), 0.001f)
    }

    @Test
    fun shortSeriesKeepsAllLabels() {
        val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), selectAxisLabelIndices(labels, widthPx = 280f, minSpacingPx = 52f))
    }

    @Test
    fun longSeriesThinsLabelsBasedOnWidth() {
        val labels = (1..90).map { "1/$it" }
        val narrow = selectAxisLabelIndices(labels, widthPx = 230f, minSpacingPx = 52f)
        val phone = selectAxisLabelIndices(labels, widthPx = 282f, minSpacingPx = 52f)
        val tablet = selectAxisLabelIndices(labels, widthPx = 500f, minSpacingPx = 52f)

        assertEquals(5, narrow.size) // floor(230 / 52) + 1 = 5
        assertEquals(6, phone.size)  // floor(282 / 52) + 1 = 6
        assertEquals(10, tablet.size) // floor(500 / 52) + 1 = 10

        listOf(narrow, phone, tablet).forEach { indices ->
            assertEquals(0, indices.first())
            assertEquals(labels.lastIndex, indices.last())
        }
    }

    @Test
    fun deduplicatesConsecutiveSameDayLabelsAndKeepsLast() {
        val labels = listOf("12/1", "12/1", "12/2", "12/5", "12/8", "12/10", "12/12", "12/25", "12/25")
        val indices = selectAxisLabelIndices(labels, widthPx = 200f, minSpacingPx = 52f)
        assertEquals(0, indices.first())
        assertEquals(labels.lastIndex, indices.last())
        val selectedLabels = indices.map { labels[it] }
        for (i in 1 until selectedLabels.size) {
            assertTrue(
                "Duplicate consecutive label ${selectedLabels[i]}",
                selectedLabels[i] != selectedLabels[i - 1],
            )
        }
    }
}
