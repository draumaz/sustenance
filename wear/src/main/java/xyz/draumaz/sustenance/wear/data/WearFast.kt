package xyz.draumaz.sustenance.wear.data

import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** This clock runs from an absolute start, independent of daily totals and time-zone changes. */
data class WearFast(
    val start: Instant,
    val goalHours: Double,
    val updatedAt: Instant,
    private val remainingKcal: Int? = null,
) {
    // The timer spans days, but yesterday’s allowance must not survive a missed sync.
    fun remainingToday(now: Instant): Int? {
        val zone = ZoneId.systemDefault()
        return remainingKcal?.takeIf { updatedAt.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate() }
    }

    val goal: Instant = start.plusMillis((goalHours * 3_600_000).toLong())
    val goalLabel: String get() = NumberFormat.getNumberInstance().format(goalHours)

    fun elapsed(now: Instant): Duration = Duration.between(start, now).coerceAtLeast(Duration.ZERO)

    fun progress(now: Instant): Double =
        (elapsed(now).toMillis() / (goalHours * 3_600_000)).coerceIn(0.0, 1.0)

    fun clock(now: Instant): String {
        val minutes = elapsed(now).toMinutes()
        return String.format(Locale.getDefault(), "%d:%02d", minutes / 60, minutes % 60)
    }
}
