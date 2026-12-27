package xyz.draumaz.sustenance.ui.summary

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.health.connect.client.records.NutritionRecord
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.WeeklyStat
import xyz.draumaz.sustenance.util.DaySummaryText
import xyz.draumaz.sustenance.util.FoodPrompts

/** The AI summary card at the top of Insights. */
sealed interface DaySummaryState {
    /** AI features are off, or nothing is logged yet, so there's no card at all. */
    data object Hidden : DaySummaryState
    data class Available(val yesterday: Boolean) : DaySummaryState
    data class Loading(val yesterday: Boolean) : DaySummaryState
    /** [yesterday] when nothing is logged today yet, so the card looks back at yesterday instead. */
    data class Ready(val summary: DaySummaryText, val yesterday: Boolean) : DaySummaryState
    data class Failed(@param:StringRes val messageRes: Int) : DaySummaryState
}

/** One goal's total and target for the day being summarised. */
internal data class GoalFact(val metric: Metric, val value: Float, val goal: Float)

/**
 * Builds the plain-English facts for a day's summary ([yesterday] or today), or null when no food
 * is logged (there's nothing to explain). English regardless of the UI language: the prompt names the output
 * language separately, and fixed units keep the numbers unambiguous.
 */
internal fun buildDayReport(
    facts: List<GoalFact>,
    logs: List<NutritionRecord>,
    deficitGoal: Boolean,
    yesterday: Boolean,
    /** Net Carb mode: the carb fact (value and goal) counts carbs minus fiber. */
    netCarbs: Boolean = false,
): String? {
    if (logs.isEmpty()) return null
    val day = if (yesterday) "yesterday" else "today"
    val goalLines = mutableListOf<String>()
    for (stat in facts) {
        if (stat.goal <= 0f) continue
        val unit = unitFor(stat.metric)
        val value = stat.value
        val goal = stat.goal
        val line = when (stat.metric) {
            Metric.CALORIC_BALANCE -> {
                // Positive is a deficit (burned more than eaten); the goal is the deficit to reach.
                val today = if (value >= 0f) "deficit of ${num(value)} $unit" else "surplus of ${num(abs(value))} $unit"
                val status = if (value >= goal) "reached" else "short by ${num(goal - value)} $unit"
                "Calorie deficit (calories burned minus eaten), a target to reach: $day a $today, goal a deficit of ${num(goal)} $unit. Status: $status."
            }
            else -> {
                val target = stat.metric.moreIsBetter
                val status = when {
                    target && value >= goal -> "reached"
                    target -> "short by ${num(goal - value)} $unit"
                    value > goal -> "over by ${num(value - goal)} $unit"
                    else -> "within the limit"
                }
                val kind = if (target) "a target to reach" else "a limit to stay under"
                val goalNote = if (stat.metric == Metric.FOOD && deficitGoal) {
                    " (set from calories burned minus the deficit goal, so it rises as they move)"
                } else ""
                "${labelFor(stat.metric, netCarbs)}, $kind: $day ${num(value)} $unit, goal ${num(goal)} $unit$goalNote. Status: $status."
            }
        }
        goalLines += "- $line"
    }

    val zone = ZoneId.systemDefault()
    val time = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    val foodLines = logs.sortedBy { it.startTime }.map { log ->
        val parts = listOfNotNull(
            log.energy?.inKilocalories?.let { "${num(it)} kcal" },
            log.protein?.inGrams?.let { "protein ${num(it)} g" },
            log.totalCarbohydrate?.inGrams?.let { "carbs ${num(it)} g" },
            log.totalFat?.inGrams?.let { "fat ${num(it)} g" },
            log.saturatedFat?.inGrams?.let { "saturated fat ${num(it)} g" },
            log.sugar?.inGrams?.let { "sugar ${num(it)} g" },
            log.dietaryFiber?.inGrams?.let { "fibre ${num(it)} g" },
            log.sodium?.inMilligrams?.let { "sodium ${num(it)} mg" },
        )
        "- ${time.format(log.startTime.atZone(zone))} ${log.name ?: "Unnamed food"}: ${parts.joinToString()}"
    }

    return buildString {
        appendLine("Goals:")
        goalLines.forEach(::appendLine)
        appendLine()
        appendLine("Food logged $day:")
        foodLines.forEach(::appendLine)
    }.trim()
}

/** Today's goal facts, straight from the Insights stats. */
internal fun todayFacts(stats: List<WeeklyStat>) = stats.map { GoalFact(it.metric, it.todayValue, it.goal) }

/**
 * Yesterday's goal facts. Goals are the same as today's, except a deficit-derived food goal,
 * which follows what was burned that day (as [InsightsViewModel] works out for today).
 */
internal fun yesterdayFacts(stats: List<WeeklyStat>, deficitGoal: Float): List<GoalFact> {
    val burned = stats.firstOrNull { it.metric == Metric.TOTAL_CALORIES }?.yesterdayValue ?: 0f
    return stats.map { stat ->
        val goal = if (stat.metric == Metric.FOOD && deficitGoal > 0f && burned > 0f) {
            (burned - deficitGoal).coerceAtLeast(0f)
        } else stat.goal
        GoalFact(stat.metric, stat.yesterdayValue, goal)
    }
}

private fun num(value: Number): String = String.format(Locale.US, "%.0f", value.toDouble())

private fun unitFor(metric: Metric): String = when (metric) {
    Metric.TOTAL_CALORIES, Metric.FOOD, Metric.CALORIC_BALANCE -> "kcal"
    Metric.SODIUM -> "mg"
    Metric.WEIGHT -> "kg"
    else -> "g"
}

private fun labelFor(metric: Metric, netCarbs: Boolean): String = when (metric) {
    Metric.TOTAL_CALORIES -> "Calories burned (activity and resting)"
    Metric.FOOD -> "Calories eaten"
    Metric.CALORIC_BALANCE -> "Calorie deficit"
    Metric.PROTEIN -> "Protein"
    Metric.CARBS -> if (netCarbs) "Net carbs (carbs minus fibre)" else "Carbs"
    Metric.FAT -> "Fat"
    Metric.SATURATED_FAT -> "Saturated fat"
    Metric.SODIUM -> "Sodium"
    Metric.SUGAR -> "Sugar"
    Metric.FIBER -> "Fibre"
    Metric.WEIGHT -> "Weight"
}

/**
 * Keep only the finished writeup in the dashboard cache, which is excluded from backups.
 * The date is when the user pressed Generate, even when the report covers yesterday.
 */
internal class DaySummaryCache(context: Context, private val today: () -> LocalDate = { LocalDate.now() }) {
    private val prefs = context.getSharedPreferences("sustenance_dashboard_cache", Context.MODE_PRIVATE)

    fun lookup(): DaySummaryState.Ready? {
        val raw = prefs.getString(KEY, null) ?: return null
        try {
            val json = JSONObject(raw)
            if (json.optString("date") == today().toString()) {
                FoodPrompts.parseDaySummary(raw)?.let {
                    return DaySummaryState.Ready(it, json.getBoolean("yesterday"))
                }
            }
        } catch (_: JSONException) {
            // A damaged entry shouldn't prevent another manual request.
        }
        prefs.edit { remove(KEY) }
        return null
    }

    // Two Insights entries can overlap during navigation. Recheck inside the lock before
    // spending a request, and never carry a response across local midnight.
    suspend fun generate(
        date: LocalDate,
        yesterday: Boolean,
        write: suspend () -> DaySummaryText,
    ): DaySummaryState.Ready? = lock.withLock {
        if (today() != date) return null
        lookup()?.let { return it }
        val summary = write()
        if (today() != date) return null
        val json = JSONObject()
            .put("date", date.toString())
            .put("yesterday", yesterday)
            .put("headline", summary.headline)
            .put("points", JSONArray(summary.points))
            .put("tomorrow", JSONArray(summary.tomorrow))
        prefs.edit { putString(KEY, json.toString()) }
        DaySummaryState.Ready(summary, yesterday)
    }

    private companion object {
        const val KEY = "insights_day_summary"
        val lock = Mutex()
    }
}
