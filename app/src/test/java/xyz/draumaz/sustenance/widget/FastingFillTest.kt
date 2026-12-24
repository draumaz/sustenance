package xyz.draumaz.sustenance.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** Checks that the fasting widget switches to a full-width fill exactly at the goal. */
class FastingFillTest {

    private val now = Instant.parse("2026-11-21T20:50:00Z")
    private fun state(hours: Long, goalHours: Float = 16f) =
        FastState(now.minus(Duration.ofHours(hours)), goalHours = goalHours, now = now)

    @Test
    fun noDataOrNoProgressDrawsNothing() {
        assertEquals(FastingFill.None, FastState(null, 16f, now).fillMode())
        assertEquals(FastingFill.None, state(0).fillMode())
        assertEquals(FastingFill.None, state(1, goalHours = 0f).fillMode())
    }

    @Test
    fun beforeTheGoalUsesThePartialFill() {
        assertEquals(FastingFill.Partial, state(8).fillMode())
        assertEquals(FastingFill.Partial, state(15, goalHours = 16f).fillMode())
    }

    @Test
    fun reachingOrPassingTheGoalUsesTheFullFill() {
        assertEquals(FastingFill.Full, state(16).fillMode())
        assertEquals(FastingFill.Full, state(22).fillMode())
    }
}
