package xyz.draumaz.sustenance.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.goalsDataStore by preferencesDataStore(name = "sustenance_goals")

/**
 * Daily targets the user is working toward. Only daily-total metrics support goals; the weekly
 * summary measures the week's daily average against these.
 */
object GoalCatalog {
    // Defaults follow US health-agency guidance for a 2,000 kcal day, taking the stricter figure
    // where agencies differ: AHA for sodium, saturated fat and sugar; the low end of the National
    // Academies' range (45% of energy) for carbs; FDA's long-standing 30%-of-energy figure for fat.
    val defaults: Map<Metric, Float> = linkedMapOf(
        Metric.TOTAL_CALORIES to 2000f,
        Metric.FOOD to 2000f,
        Metric.CALORIC_BALANCE to 0f,
        Metric.PROTEIN to 50f,
        Metric.CARBS to 225f,
        Metric.FAT to 65f,
        Metric.SATURATED_FAT to 13f,
        Metric.SODIUM to 1500f,
        Metric.SUGAR to 25f,
        Metric.FIBER to 28f,
    )
    val metrics: List<Metric> get() = defaults.keys.toList()
}

class GoalsRepository(private val context: Context) {

    private fun key(metric: Metric) = floatPreferencesKey("goal_${metric.key}")
    private val weightGoalStartKey = floatPreferencesKey("goal_weight_start")
    private val updatedAtKey = longPreferencesKey("goals_updated_at")

    /** Invoked after a local user edit so the sync worker can push updated goals. */
    @Volatile
    var onLocalGoalsChanged: (() -> Unit)? = null

    private fun readGoalsMap(prefs: androidx.datastore.preferences.core.Preferences): Map<Metric, Float> {
        val map = LinkedHashMap<Metric, Float>()
        GoalCatalog.metrics.forEach { metric ->
            map[metric] = prefs[key(metric)] ?: GoalCatalog.defaults.getValue(metric)
        }
        // Weight is an optional target stored canonically in kg; omit when unset or cleared.
        prefs[key(Metric.WEIGHT)]?.takeIf { it > 0f }?.let { map[Metric.WEIGHT] = it }
        return map
    }

    val goals: Flow<Map<Metric, Float>> = context.goalsDataStore.data.map(::readGoalsMap)

    /** Starting body weight (canonical kg) recorded when the current weight goal was set. */
    val weightGoalStartKg: Flow<Float?> = context.goalsDataStore.data.map { prefs ->
        prefs[weightGoalStartKey]?.takeIf { it > 0f }
    }

    suspend fun goalsSnapshot(): Pair<Map<Metric, Float>, Long> {
        val prefs = context.goalsDataStore.data.first()
        return readGoalsMap(prefs) to (prefs[updatedAtKey] ?: 0L)
    }

    suspend fun setGoal(
        metric: Metric,
        value: Float,
        weightStartKg: Float? = null,
        updateWeightStart: Boolean = false,
    ) {
        context.goalsDataStore.edit { prefs ->
            if (metric == Metric.WEIGHT) {
                if (value <= 0f) {
                    prefs.remove(key(metric))
                    prefs.remove(weightGoalStartKey)
                } else {
                    prefs[key(metric)] = value
                    if (updateWeightStart) {
                        if (weightStartKg != null && weightStartKg > 0f) {
                            prefs[weightGoalStartKey] = weightStartKg
                        } else {
                            prefs.remove(weightGoalStartKey)
                        }
                    }
                }
            } else {
                prefs[key(metric)] = value
            }
            prefs[updatedAtKey] = System.currentTimeMillis()
        }
        onLocalGoalsChanged?.invoke()
    }

    suspend fun setGoals(
        values: Map<Metric, Float>,
        weightStartKg: Float? = null,
        updateWeightStart: Boolean = false,
    ) {
        context.goalsDataStore.edit { prefs ->
            values.forEach { (metric, value) ->
                if (metric == Metric.WEIGHT) {
                    if (value <= 0f) {
                        prefs.remove(key(metric))
                        prefs.remove(weightGoalStartKey)
                    } else {
                        prefs[key(metric)] = value
                        if (updateWeightStart) {
                            if (weightStartKg != null && weightStartKg > 0f) {
                                prefs[weightGoalStartKey] = weightStartKg
                            } else {
                                prefs.remove(weightGoalStartKey)
                            }
                        }
                    }
                } else {
                    prefs[key(metric)] = value
                }
            }
            prefs[updatedAtKey] = System.currentTimeMillis()
        }
        onLocalGoalsChanged?.invoke()
    }

    suspend fun stampIfUnset(): Long {
        var result = 0L
        context.goalsDataStore.edit { prefs ->
            val current = prefs[updatedAtKey] ?: 0L
            result = if (current == 0L) {
                System.currentTimeMillis().also { prefs[updatedAtKey] = it }
            } else {
                current
            }
        }
        return result
    }

    /** Applies goals pulled from the sync server if they are newer than the local copy (or when [force] is true on initial opt-in). */
    suspend fun applySyncedGoals(values: Map<Metric, Float>, updatedAtEpochMs: Long, force: Boolean = false): Boolean {
        var applied = false
        context.goalsDataStore.edit { prefs ->
            val localUpdated = prefs[updatedAtKey] ?: 0L
            if (force || updatedAtEpochMs >= localUpdated) {
                values.forEach { (metric, value) ->
                    if (metric == Metric.WEIGHT) {
                        if (value <= 0f) {
                            prefs.remove(key(metric))
                            prefs.remove(weightGoalStartKey)
                        } else {
                            if (prefs[key(metric)] != value) prefs.remove(weightGoalStartKey)
                            prefs[key(metric)] = value
                        }
                    } else {
                        prefs[key(metric)] = value
                    }
                }
                prefs[updatedAtKey] = updatedAtEpochMs
                applied = true
            }
        }
        return applied
    }
}
