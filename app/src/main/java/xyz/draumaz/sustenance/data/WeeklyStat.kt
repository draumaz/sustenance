package xyz.draumaz.sustenance.data

/** Today's performance vs goal and yesterday's comparison for a metric. */
data class WeeklyStat(
    val metric: Metric,
    val perDay: List<SeriesPoint>,   // last 7 days, oldest → newest
    val todayValue: Float,
    /** Yesterday's whole day (the AI summary's look back at yesterday reads this). */
    val yesterdayValue: Float,
    val goal: Float,
    val insight: String? = null,
    /**
     * Yesterday up to this time of day: the fair comparison for a day still under way. Null
     * when it couldn't be read, and the comparison falls back to [yesterdayValue].
     */
    val yesterdaySoFarValue: Float? = null,
) {
    /** 0f..1f progress of today toward the goal. */
    val progress: Float get() {
        if (goal <= 0f) return 0f
        val current = if (metric == Metric.CALORIC_BALANCE) todayValue.coerceAtLeast(0f) else todayValue
        return (current / goal).coerceIn(0f, 1f)
    }

    /** Change from yesterday at the same time of day, as a percentage. */
    val deltaPercent: Float? get() {
        val current = if (metric == Metric.CALORIC_BALANCE) -todayValue else todayValue
        val yesterday = yesterdaySoFarValue ?: yesterdayValue
        val prior = if (metric == Metric.CALORIC_BALANCE) -yesterday else yesterday
        val absPrior = kotlin.math.abs(prior)
        return if (absPrior > 0f) (current - prior) / absPrior * 100f else null
    }
}
