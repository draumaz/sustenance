package xyz.draumaz.sustenance.data

import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.DateFormat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.response.ChangesResponse
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import java.util.UUID
import xyz.draumaz.sustenance.util.FoodNutrients
import xyz.draumaz.sustenance.util.FoodSource
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.isActive
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

/**
 * Thin, read-only wrapper around Health Connect. Knows how to turn each [Metric] into a dashboard
 * summary or a full detail series. All public reads swallow per-metric errors so one missing data
 * type never blanks the whole dashboard.
 */
class HealthConnectManager(internal val context: Context) {

    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val dowFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE")
    private val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")
    private val shortDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d")
    // Follows the device's 12/24-hour setting, like the dashboard's fasting timer.
    private val timeFmt: DateTimeFormatter
        get() = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a")

    val client: HealthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

    // Scope for the changes poller; lives as long as the manager, which is an app singleton.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _localChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * Signals that Health Connect data may have changed. Our own writes emit immediately, and
     * a polling loop watches HC's changes feed so writes from *other* apps surface while the
     * app is open too. HC has no push API; without this, cross-app writes used to sit unnoticed
     * until a manual refresh or the 30-minute widget worker.
     */
    val changes: SharedFlow<Unit> = merge(
        _localChanges.asSharedFlow(),
        polledChanges(),
    ).shareIn(scope, SharingStarted.WhileSubscribed(5000))

    /** Per-metric data-type read permissions (used for the dashboard's per-tile lock state). */
    val metricPermissions: Set<String> =
        Metric.entries.asSequence().map { HealthPermission.getReadPermission(recordClass(it)) }.toSet()

    /** Permissions required for logging food. */
    val writePermissions: Set<String> = setOf(HealthPermission.getWritePermission(NutritionRecord::class))

    /** Extra write permission needed to pull burned-calorie records from a sync server. */
    val syncCaloriesWritePermission: String = HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class)

    /** Extra write permission needed to pull weight records from a sync server. */
    val syncWeightWritePermission: String = HealthPermission.getWritePermission(WeightRecord::class)

    /** Extra access requested only after data permissions are held (HC requires a separate step). */
    val extraPermissions: Set<String> = setOf(PERMISSION_READ_IN_BACKGROUND, PERMISSION_READ_HISTORY)

    /** Everything we request: the data types plus background + history access. */
    val permissions: Set<String> = metricPermissions + writePermissions + extraPermissions

    /** Invoked after a local nutrition insert/delete so the sync worker can push immediately. */
    @Volatile
    var onLocalNutritionWritten: (() -> Unit)? = null

    /** Invoked before deleting a nutrition record by HC ID so sync can enqueue a tombstone. */
    @Volatile
    var onLocalNutritionDeleted: ((hcRecordId: String) -> Unit)? = null

    fun availability(): Int = HealthConnectClient.getSdkStatus(context)

    val isAvailable: Boolean get() = availability() == HealthConnectClient.SDK_AVAILABLE

    suspend fun grantedPermissions(): Set<String> =
        client.permissionController.getGrantedPermissions()

    fun permissionFor(metric: Metric): String =
        HealthPermission.getReadPermission(recordClass(metric))

    suspend fun isGranted(metric: Metric): Boolean {
        val granted = runCatchingCancellable { grantedPermissions() }.getOrDefault(emptySet())
        return if (metric == Metric.CALORIC_BALANCE) {
            (HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) in granted) &&
                    (HealthPermission.getReadPermission(NutritionRecord::class) in granted)
        } else {
            permissionFor(metric) in granted
        }
    }

    suspend fun writeNutrition(
        nutrients: FoodNutrients,
        servingCount: Double,
        timestamp: Instant = Instant.now(),
        logId: UUID = UUID.randomUUID(),
    ) {
        val baseQuantity = "(\\d+(?:[.,]\\d+)?)".toRegex().find(nutrients.servingSize)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() ?: 100.0
        val totalQuantity = kotlin.math.round(baseQuantity * servingCount).toInt()
        val entryName = "${cleanFoodName(nutrients.foodItem)} ($totalQuantity${nutrients.servingUnit})"

        val record = NutritionRecord(
            startTime = timestamp,
            endTime = timestamp.plusSeconds(1),
            startZoneOffset = ZoneId.systemDefault().rules.getOffset(timestamp),
            endZoneOffset = ZoneId.systemDefault().rules.getOffset(timestamp),
            name = entryName,
            energy = Energy.kilocalories((nutrients.calories * servingCount).coerceAtLeast(0.0)),
            protein = Mass.grams((nutrients.protein * servingCount).coerceAtLeast(0.0)),
            totalCarbohydrate = Mass.grams((nutrients.carbs * servingCount).coerceAtLeast(0.0)),
            totalFat = Mass.grams((nutrients.fat * servingCount).coerceAtLeast(0.0)),
            dietaryFiber = nutrients.fiber?.let { Mass.grams((it * servingCount).coerceAtLeast(0.0)) },
            sugar = nutrients.sugar?.let { Mass.grams((it * servingCount).coerceAtLeast(0.0)) },
            saturatedFat = nutrients.saturatedFat?.let { Mass.grams((it * servingCount).coerceAtLeast(0.0)) },
            caffeine = nutrients.totalCaffeineMg(servingCount)?.let { Mass.milligrams(it) },
            sodium = nutrients.sodium?.let { Mass.milligrams((it * servingCount).coerceAtLeast(0.0)) },
            metadata = Metadata.manualEntry(
                clientRecordId = "sustenance:$logId",
                clientRecordVersion = 1L,
            ),
        )
        // Failures propagate unchanged so callers can tell a SecurityException (missing write
        // permission) apart from other errors.
        client.insertRecords(listOf(record))
        _localChanges.tryEmit(Unit)
        onLocalNutritionWritten?.invoke()
    }

    /**
     * Polls HC's changes feed for writes made by other apps. Re-requests a token whenever a read
     * fails (permissions revoked, token expired) so polling resumes once access returns. Backs
     * off after consecutive failures — the poll keeps running while ViewModels subscribe, and
     * without READ_HEALTH_DATA_IN_BACKGROUND every backgrounded poll would be refused.
     */
    private fun polledChanges(): Flow<Unit> = flow {
        var token: String? = null
        var failures = 0
        while (currentCoroutineContext().isActive) {
            val current = token
            if (current == null) {
                // Fetched before the first wait so writes in the first poll interval aren't missed.
                token = runChangesCatching { requestChangesToken() }
                if (token == null) failures++
            } else {
                val response = runChangesCatching { client.getChanges(current) }
                when {
                    response == null -> { token = null; failures++ }
                    response.changesTokenExpired -> { token = null; emit(Unit) } // may have missed some
                    else -> {
                        // Only a successful read resets the backoff: a token can often still be
                        // fetched while every getChanges is refused (backgrounded), and resetting
                        // on the token alone would poll at full rate forever.
                        failures = 0
                        token = response.nextChangesToken
                        if (response.changes.isNotEmpty()) emit(Unit)
                    }
                }
            }
            delay((CHANGE_POLL_SECONDS * (1L shl failures.coerceAtMost(4))).seconds)
        }
    }

    /**
     * HC refuses a token unless every requested type is readable, so ask only for granted types;
     * with partial grants, requesting all of them meant the poll never ran.
     */
    private suspend fun requestChangesToken(): String {
        val granted = grantedPermissions()
        val types = recordTypes().filter { HealthPermission.getReadPermission(it) in granted }.toSet()
        if (types.isEmpty()) throw SecurityException("No readable record types")
        return client.getChangesToken(ChangesTokenRequest(types, emptySet()))
    }

    /** Like runCatching, but rethrows cancellation instead of swallowing it. */
    private suspend fun <T> runChangesCatching(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun recordTypes(): Set<KClass<out Record>> = Metric.entries.map { recordClass(it) }.toSet()

    // ---- Dashboard -----------------------------------------------------------------------------

    /**
     * The food goal implied by a caloric-balance goal on a given day: the day's energy burned
     * minus the target balance. Today's burn is projected (see [projectedDayBurn]), so the goal
     * is what the whole day allows rather than 0 until enough has been burned. Null when there's
     * no balance goal or no energy data.
     */
    suspend fun foodGoalForBalance(balanceGoal: Float, dateOffset: Int): Float? {
        if (balanceGoal == 0f) return null
        val days = readDailySeries(Metric.TOTAL_CALORIES, 1 + BurnHistoryDays, dateOffset).map { it.value }
        val energyOnDay = if (dateOffset == 0) projectedDayBurn(days) else days.lastOrNull() ?: 0f
        return if (energyOnDay > 0) (energyOnDay - balanceGoal).coerceAtLeast(0f) else null
    }

    fun initialSummaries(
        goals: Map<Metric, Float> = emptyMap(),
        isKeto: Boolean = false
    ): List<MetricSummary> {
        return Metric.entries.map { metric ->
            val titleOverride = if (isKeto && metric == Metric.CARBS) {
                context.getString(R.string.metric_net_carbs)
            } else null
            MetricSummary(
                metric = metric,
                value = "-",
                caption = null,
                hasData = false,
                granted = true,
                spark = emptyList(),
                goal = goals[metric],
                titleOverride = titleOverride
            )
        }
    }

    suspend fun readDashboard(
        goals: Map<Metric, Float> = emptyMap(),
        isKeto: Boolean = false,
        dateOffset: Int = 0,
        weightUnit: WeightUnit = WeightUnit.defaultForRegion(),
        weightGoalStartKg: Float? = null,
    ): List<MetricSummary> = coroutineScope {
        val weightGoalStart = weightGoalStartKg?.let { weightUnit.fromKg(it) }
        val granted = runCatchingCancellable { grantedPermissions() }.getOrDefault(emptySet())
        val deferredSummaries = Metric.entries.map { metric ->
            async {
                val has = granted.isEmpty() || granted.contains(permissionFor(metric))
                val goal = goals[metric]?.let { if (metric == Metric.WEIGHT) weightUnit.fromKg(it) else it }
                if (!has) {
                    MetricSummary(metric, "-", null, hasData = false, granted = false, goal = goal)
                } else {
                    runCatchingCancellable { summarize(metric, goal, dateOffset, weightUnit, weightGoalStart) }
                        .getOrElse { e ->
                            // Lock the tile only when the permission is verifiably gone right now;
                            // anything else (IPC hiccup, one failed record type) stays "no data"
                            // so a transient error never looks like a revoked grant. HC's own
                            // granted-permissions state is authoritative — no string matching.
                            val revoked = e is SecurityException && !isGranted(metric)
                            MetricSummary(metric, "-", context.getString(R.string.no_data), hasData = false, granted = !revoked, goal = goal)
                        }
                }
            }
        }
        val rawSummaries = withFoodLeftOnBalance(deferredSummaries.awaitAll())

        if (!isKeto) return@coroutineScope rawSummaries

        // Net Carb mode counts carbs minus fiber, goal included: the headline, what's left, and
        // the spark (which drives the card's fill, the widget, the watch and the log warnings)
        // are all net, so they agree with each other.
        val fiberSummary = rawSummaries.find { it.metric == Metric.FIBER }
        val carbsSummary = rawSummaries.find { it.metric == Metric.CARBS }

        if (carbsSummary != null && fiberSummary != null && carbsSummary.granted && fiberSummary.granted) {
            // Both sparks end on the same day; a day without fiber data counts as no fiber.
            val fiberSpark = fiberSummary.spark
            val netSpark = carbsSummary.spark.mapIndexed { i, carbs ->
                val fiber = fiberSpark.getOrNull(fiberSpark.size - carbsSummary.spark.size + i) ?: 0f
                (carbs - fiber).coerceAtLeast(0f)
            }
            val netCarbs = netSpark.lastOrNull() ?: 0f
            val goal = goals[Metric.CARBS]

            val unit = context.getString(Metric.CARBS.unitRes)
            val displayValue = if (!carbsSummary.hasData) {
                carbsSummary.value
            } else if (goal != null && goal > 0) {
                val diff = netCarbs - goal
                val absDiff = if (diff < 0) -diff else diff
                val label = context.getString(if (diff >= 0) R.string.over else R.string.left)
                "${Metric.CARBS.formatValue(netCarbs)}$unit (${Metric.CARBS.formatValue(absDiff)} $label)"
            } else "${Metric.CARBS.formatValue(netCarbs)}$unit"

            val netCarbsSummary = carbsSummary.copy(
                titleOverride = context.getString(R.string.metric_net_carbs),
                value = displayValue,
                spark = netSpark,
            )

            return@coroutineScope rawSummaries.map { if (it.metric == Metric.CARBS) netCarbsSummary else it }
        }

        return@coroutineScope rawSummaries
    }

    internal fun withFoodLeftOnBalance(summaries: List<MetricSummary>): List<MetricSummary> {
        val balance = summaries.find { it.metric == Metric.CALORIC_BALANCE && it.hasData } ?: return summaries
        // Health Connect balance is burned minus eaten. Compare the same live value
        // used in the headline with the signed goal, even before the deficit is earned.
        val goal = balance.goal
        val diff = if (goal != null && goal != 0f) {
            (balance.spark.lastOrNull() ?: return summaries) - goal
        } else {
            val food = summaries.find { it.metric == Metric.FOOD && it.hasData } ?: return summaries
            (food.goal ?: return summaries) - (food.spark.lastOrNull() ?: return summaries)
        }
        val label = context.getString(if (diff >= 0f) R.string.left_to_eat else R.string.over)
        val unit = context.getString(Metric.FOOD.unitRes)
        val suffix = " (${Metric.FOOD.formatValue(abs(diff))} $unit $label)"
        return summaries.map {
            if (it === balance) it.copy(value = it.value + suffix) else it
        }
    }

    private fun unitFor(metric: Metric, weightUnit: WeightUnit): String =
        context.getString(if (metric == Metric.WEIGHT) weightUnit.unitRes else metric.unitRes)

    private suspend fun summarize(
        metric: Metric,
        goal: Float?,
        dateOffset: Int,
        weightUnit: WeightUnit = WeightUnit.defaultForRegion(),
        weightGoalStart: Float? = null,
    ): MetricSummary {
        val unit = unitFor(metric, weightUnit)
        return when (metric.kind) {
            MetricKind.DAILY_TOTAL -> {
                val points = series(metric, days = 7 + dateOffset, weightUnit = weightUnit)
                if (points.size <= dateOffset) {
                    return MetricSummary(metric, "-", context.getString(R.string.no_data), hasData = false, granted = true, goal = goal)
                }
                val targetIdx = points.size - 1 - dateOffset
                val spark = points.map { it.value }.take(targetIdx + 1).takeLast(7)
                val today = points[targetIdx].value
                val yesterday = if (targetIdx >= 1) points[targetIdx - 1].value else 0f
                val displayValue = when {
                    metric == Metric.CALORIC_BALANCE -> {
                        val absToday = if (today < 0) -today else today
                        val sign = if (today > 0) "-" else if (today < 0) "+" else ""
                        // readDashboard appends what's left of the food goal: this card has the
                        // room for it that Food's half-width one lacks.
                        "$sign${metric.formatValue(absToday)}$unit"
                    }
                    // Food's "(… left)" doesn't fit its half-width card beside Total energy, nor
                    // the watch's row; its progress fill shows what's left instead.
                    metric == Metric.TOTAL_CALORIES || metric == Metric.FOOD -> "${metric.formatValue(today)}$unit"
                    goal != null -> {
                        val diff = today - goal
                        val absDiff = if (diff < 0) -diff else diff
                        val label = context.getString(if (diff >= 0) R.string.over else R.string.left)
                        "${metric.formatValue(today)}$unit (${metric.formatValue(absDiff)} $label)"
                    }
                    else -> "${metric.formatValue(today)}$unit"
                }

                val displayCaption = if (metric == Metric.CALORIC_BALANCE) {
                    val absYesterday = if (yesterday < 0) -yesterday else yesterday
                    val label = context.getString(if (yesterday < 0) R.string.surplus else R.string.deficit)
                    context.getString(R.string.prior, "${metric.formatValue(absYesterday)}$unit $label")
                } else {
                    context.getString(R.string.prior, "${metric.formatValue(yesterday)}$unit")
                }

                MetricSummary(
                    metric = metric,
                    value = displayValue,
                    caption = displayCaption,
                    hasData = true,
                    granted = true,
                    spark = spark,
                    goal = goal,
                )
            }
            MetricKind.LATEST -> {
                val points = latestSeries(metric, days = 90, dateOffset = dateOffset, weightUnit = weightUnit)
                val last = points.lastOrNull()
                    ?: return MetricSummary(metric, "-", context.getString(R.string.no_data), hasData = false, granted = true, goal = goal)
                val spark = points.takeLast(7).map { it.value }
                val valueStr = if (metric == Metric.WEIGHT && goal != null && goal > 0f) {
                    val diff = abs(last.value - goal)
                    if (diff < 0.05f) {
                        "${metric.formatValue(last.value)} $unit (${context.getString(R.string.widget_fasting_goal_reached)})"
                    } else {
                        "${metric.formatValue(last.value)} $unit (${context.getString(R.string.to_goal, "${metric.formatValue(diff)} $unit")})"
                    }
                } else {
                    "${metric.formatValue(last.value)} $unit"
                }
                val effectiveGoalStart = if (metric == Metric.WEIGHT && goal != null && goal > 0f) {
                    weightGoalStart?.takeIf { it > 0f }
                        ?: xyz.draumaz.sustenance.ui.components.defaultWeightBaseline(
                            points.map { it.value },
                            last.value,
                            goal,
                        )
                } else null
                MetricSummary(
                    metric = metric,
                    value = valueStr,
                    caption = context.getString(R.string.as_of, dayFmt.format(last.time.atZone(zone))),
                    hasData = true,
                    granted = true,
                    spark = spark,
                    goal = goal,
                    goalStart = effectiveGoalStart,
                )
            }
        }
    }

    // ---- Detail --------------------------------------------------------------------------------

    suspend fun deleteRecord(recordId: String) {
        onLocalNutritionDeleted?.invoke(recordId)
        client.deleteRecords(
            recordType = NutritionRecord::class,
            recordIdsList = listOf(recordId),
            clientRecordIdsList = emptyList()
        )
        _localChanges.tryEmit(Unit)
        onLocalNutritionWritten?.invoke()
    }

    // ---- Sync helpers --------------------------------------------------------------------------

    /** Reads every record of [type] across all available history (or 30 days without history grant). */
    suspend fun readAllRecordsForSync(type: KClass<out Record>, hasHistoryPermission: Boolean): List<Record> {
        val start = if (hasHistoryPermission) {
            Instant.EPOCH
        } else {
            Instant.now().minus(Duration.ofDays(30))
        }
        return read(type, start, Instant.now())
    }

    /**
     * Aggregates [TotalCaloriesBurnedRecord] into one daily total per local calendar day.
     * Queries 30-day chunks (stopping after 2 consecutive empty chunks) so each Health Connect
     * IPC call stays fast even with 100k+ watch samples.
     */
    suspend fun readDailyBurnTotalsForSync(
        hasHistoryPermission: Boolean,
        onChunkRead: ((daysFound: Int) -> Unit)? = null,
    ): Map<LocalDate, Double> {
        val today = LocalDate.now(zone)
        if (!hasHistoryPermission) {
            return readDailyBurnRange(today.minusDays(30), today.plusDays(1)).also {
                onChunkRead?.invoke(it.size)
            }
        }
        val out = linkedMapOf<LocalDate, Double>()
        var emptyChunks = 0
        var windowEnd = today.plusDays(1)
        // Walk backwards in 30-day chunks (up to ~3 years), stopping once we hit 60 empty days.
        repeat(36) {
            val windowStart = windowEnd.minusDays(30)
            val chunk = readDailyBurnRange(windowStart, windowEnd)
            if (chunk.isEmpty()) {
                emptyChunks++
                if (emptyChunks >= 2) return out
            } else {
                emptyChunks = 0
                out.putAll(chunk)
                onChunkRead?.invoke(out.size)
            }
            windowEnd = windowStart
        }
        return out
    }

    /** Aggregates [TotalCaloriesBurnedRecord] for a specific set of changed local dates. */
    suspend fun readDailyBurnTotalsForDates(dates: Set<LocalDate>): Map<LocalDate, Double> {
        if (dates.isEmpty()) return emptyMap()
        val minDate = dates.min()
        val maxDate = dates.max()
        return readDailyBurnRange(minDate, maxDate.plusDays(1)).filterKeys { it in dates }
    }

    private suspend fun readDailyBurnRange(startDate: LocalDate, endExclusive: LocalDate): Map<LocalDate, Double> {
        // Clamp today's upper bound to "now" (matching dailyTotalSeries) so wearables that
        // pre-populate BMR records through midnight don't inflate today's synced burn total.
        val today = LocalDate.now(zone)
        val endDateTime = if (endExclusive.isAfter(today)) {
            LocalDateTime.now(zone)
        } else {
            endExclusive.atStartOfDay()
        }
        val range = TimeRangeFilter.between(startDate.atStartOfDay(), endDateTime)
        // Exclude Sustenance's own synced burn records so a device without a watch never echoes
        // pulled daily burn buckets back to the server (and watch devices never double-count them).
        val summary = client.aggregate(
            AggregateRequest(
                metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                timeRangeFilter = range,
            )
        )
        val nonSustenanceOrigins = summary.dataOrigins.filterTo(mutableSetOf()) {
            it.packageName != context.packageName && !it.packageName.startsWith("xyz.draumaz.sustenance")
        }
        if (nonSustenanceOrigins.isEmpty()) return emptyMap()

        val buckets = client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(
                metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                timeRangeFilter = range,
                timeRangeSlicer = Period.ofDays(1),
                dataOriginFilter = nonSustenanceOrigins,
            )
        )
        val out = linkedMapOf<LocalDate, Double>()
        for (bucket in buckets) {
            val kcal = bucket.result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: continue
            if (kcal > 0.0) {
                out[bucket.startTime.toLocalDate()] = kcal
            }
        }
        return out
    }

    suspend fun requestSyncChangesToken(types: Set<KClass<out Record>>): String =
        client.getChangesToken(ChangesTokenRequest(types, emptySet()))

    suspend fun getSyncChanges(token: String): ChangesResponse =
        client.getChanges(token)

    /** Upserts records pulled from a sync server in batches of 500. */
    suspend fun upsertSyncedRecords(records: List<Record>) {
        if (records.isEmpty()) return
        records.chunked(500).forEach { batch ->
            client.insertRecords(batch)
        }
        _localChanges.tryEmit(Unit)
    }

    /**
     * Replaces Sustenance's own [TotalCaloriesBurnedRecord]s for the days covered by [records]
     * before inserting the fresh coalesced daily buckets. Health Connect's time-range delete only
     * removes records owned by this package, clearing any stale pre-coalescing or higher-version
     * synced burn rows without touching native watch/fitness data.
     */
    suspend fun replaceSyncedDailyBurnRecords(records: List<TotalCaloriesBurnedRecord>) {
        if (records.isEmpty()) return
        val dates = records.mapTo(sortedSetOf()) { it.startTime.atZone(zone).toLocalDate() }
        if (dates.size <= 14) {
            for (date in dates) {
                val start = date.atStartOfDay(zone).toInstant()
                val end = date.plusDays(1).atStartOfDay(zone).toInstant()
                client.deleteRecords(TotalCaloriesBurnedRecord::class, TimeRangeFilter.between(start, end))
            }
        } else {
            val start = dates.first().atStartOfDay(zone).toInstant()
            val end = dates.last().plusDays(1).atStartOfDay(zone).toInstant()
            client.deleteRecords(TotalCaloriesBurnedRecord::class, TimeRangeFilter.between(start, end))
        }
        upsertSyncedRecords(records)
    }

    /** Deletes synced records matching [recordIds] and/or [clientRecordIds]. */
    suspend fun deleteSyncedRecords(
        type: KClass<out Record>,
        recordIds: List<String>,
        clientRecordIds: List<String>,
    ) {
        if (recordIds.isEmpty() && clientRecordIds.isEmpty()) return
        client.deleteRecords(
            recordType = type,
            recordIdsList = recordIds,
            clientRecordIdsList = clientRecordIds,
        )
        _localChanges.tryEmit(Unit)
    }

    fun notifyExternalChange() {
        _localChanges.tryEmit(Unit)
    }

    suspend fun readHistory(): List<HistoryItem> {
        return runCatchingCancellable {
            val end = Instant.now()
            val start = end - java.time.Duration.ofDays(30)
            val records = read(NutritionRecord::class, start, end).filterIsInstance<NutritionRecord>()
                .filter { it.metadata.dataOrigin.packageName == context.packageName }

            val allHistory = records.map { r ->
                val nutrients = extractNutrients(r)
                HistoryItem(
                    nutrients = nutrients,
                    timestamp = r.startTime,
                    accentColor = Metric.computeFoodAccentColor(
                        nutrients.calories, nutrients.protein, nutrients.carbs,
                        nutrients.fat, nutrients.sugar ?: 0.0, nutrients.sodium ?: 0.0
                    )
                )
            }

            allHistory.groupBy { it.nutrients.foodItem }.map { (_, items) ->
                // Pick the most representative serving size:
                // 1. Most frequent serving size
                // 2. Smallest calories (likely the base unit)
                // 3. Most recent
                val groupsByServing = items.groupBy { it.nutrients.servingSize }
                val bestServingGroup = groupsByServing.values.maxWith(
                    compareBy<List<HistoryItem>> { it.size }
                        .thenByDescending { it.first().nutrients.calories }
                        .thenBy { it.maxOf { i -> i.timestamp } }
                )
                
                val representative = bestServingGroup.maxBy { it.timestamp }
                // For the history list, we use the latest timestamp of ANY variation 
                // to keep the food at the top if recently eaten.
                representative.copy(timestamp = items.maxOf { it.timestamp })
            }.sortedByDescending { it.timestamp }
        }.getOrElse { emptyList() }
    }

    /**
     * How many times this app logged [foodName] within [window] either side of [around]. Names are
     * matched the way they're stored: ignoring case and the "(123g)" serving suffix.
     */
    suspend fun countLogsOf(foodName: String, around: Instant, window: Duration): Int {
        val target = cleanFoodName(foodName)
        return runCatchingCancellable {
            read(NutritionRecord::class, around - window, around + window)
                .filterIsInstance<NutritionRecord>()
                .filter { it.metadata.dataOrigin.packageName == context.packageName }
                .count { cleanFoodName(it.name.orEmpty()).equals(target, ignoreCase = true) }
        }.getOrDefault(0)
    }

    suspend fun readLastFoodLogTime(threshold: Double = 0.0): Instant? {
        return runCatchingCancellable {
            val end = Instant.now()
            val start = end.minus(java.time.Duration.ofDays(30))
            val records = client.readRecords(
                ReadRecordsRequest(
                    recordType = NutritionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(start, end),
                    ascendingOrder = false,
                    pageSize = 100
                )
            ).records
            
            if (threshold <= 0.0) {
                records.firstOrNull()?.startTime
            } else {
                records.firstOrNull { (it.energy?.inKilocalories ?: 0.0) >= threshold }?.startTime
            }
        }.getOrNull()
    }

    suspend fun readLongestFastingStretch(dateOffset: Int, threshold: Double = 0.0): FastingStretch? {
        if (dateOffset <= 0) return null
        return runCatchingCancellable {
            val zone = ZoneId.systemDefault()
            val targetDate = LocalDate.now().minusDays(dateOffset.toLong())
            val dayStart = targetDate.atStartOfDay(zone).toInstant()
            val dayEnd = targetDate.plusDays(1).atStartOfDay(zone).toInstant()
            val now = Instant.now()
            val effectiveDayEnd = if (dayEnd.isAfter(now)) now else dayEnd

            val queryStart = dayStart.minus(java.time.Duration.ofDays(2))
            val queryEnd = dayEnd.plus(java.time.Duration.ofDays(2))

            // All pages: a single 1000-record page could cut off the target day's meals.
            val records = read(NutritionRecord::class, queryStart, queryEnd)
                .filterIsInstance<NutritionRecord>()

            val mealTimes = records
                .filter { (it.energy?.inKilocalories ?: 0.0) >= threshold }
                .map { it.startTime }
                .distinct()
                .sorted()

            val dayMealTimes = mealTimes.filter { it >= dayStart && it < effectiveDayEnd }
            if (dayMealTimes.isEmpty()) return@runCatchingCancellable null

            val firstMeal = dayMealTimes.first()
            val intervals = mutableListOf<FastingStretch>()

            for (i in 0 until mealTimes.size - 1) {
                val m1 = mealTimes[i]
                val m2 = mealTimes[i + 1]
                if (m1 >= firstMeal && m1 < effectiveDayEnd && m2 < effectiveDayEnd) {
                    if (m1 < m2) {
                        intervals.add(FastingStretch(m1, m2))
                    }
                }
            }

            intervals.maxByOrNull { it.duration }
        }.getOrNull()
    }

    private fun extractNutrients(r: NutritionRecord): FoodNutrients {
        val rawName = r.name ?: context.getString(R.string.unknown_food)
        val servingMatch = SERVING_SUFFIX.find(rawName)
        val servingSize = servingMatch?.value?.trim()?.removeSurrounding("(", ")") ?: "1 serving"

        return FoodNutrients(
            source = FoodSource.HISTORY,
            foodItem = cleanFoodName(rawName),
            servingSize = servingSize,
            calories = r.energy?.inKilocalories ?: 0.0,
            protein = r.protein?.inGrams ?: 0.0,
            carbs = r.totalCarbohydrate?.inGrams ?: 0.0,
            fat = r.totalFat?.inGrams ?: 0.0,
            fiber = r.dietaryFiber?.inGrams,
            sugar = r.sugar?.inGrams,
            saturatedFat = r.saturatedFat?.inGrams,
            caffeineMg = r.caffeine?.inMilligrams,
            sodium = r.sodium?.inMilligrams
        )
    }

    suspend fun readDetail(
        metric: Metric,
        goal: Float? = null,
        isCaloricBalanceActive: Boolean = false,
        dateOffset: Int = 0,
        /** Net Carb mode: CARBS reads carbs minus fiber. */
        netCarbs: Boolean = false,
        weightUnit: WeightUnit = WeightUnit.defaultForRegion(),
    ): MetricDetail {
        val isGoalEditable = (metric.kind == MetricKind.DAILY_TOTAL && !(metric == Metric.FOOD && isCaloricBalanceActive)) ||
            metric == Metric.WEIGHT
        val unitRes = if (metric == Metric.WEIGHT) weightUnit.unitRes else metric.unitRes
        return runCatchingCancellable {
            val days = if (metric.kind == MetricKind.DAILY_TOTAL) 7 else 90
            val points = series(metric, days, dateOffset, netCarbs, weightUnit)
            val unit = context.getString(unitRes)

            if (points.isEmpty()) {
                return MetricDetail(metric, "-", context.getString(R.string.no_data_recorded), emptyList(), goal = goal, isGoalEditable = isGoalEditable, unitRes = unitRes)
            }
            val values = points.map { it.value }
            val headline: String
            val caption: String?
            val stats: List<Pair<String, String>>
            val dayCaption = if (dateOffset == 0) {
                context.getString(R.string.today_label)
            } else {
                dayFmt.format(points.last().time.atZone(zone))
            }
            if (metric.kind == MetricKind.DAILY_TOTAL) {
                when {
                    metric == Metric.FOOD && isCaloricBalanceActive && goal != null -> {
                        headline = "${metric.formatValue(points.last().value)}/${metric.formatValue(goal)} $unit"
                        caption = null
                    }
                    metric == Metric.CALORIC_BALANCE && goal != null && goal > 0 -> {
                        val today = points.last().value
                        val diff = goal - today
                        headline = when {
                            diff > 0 -> context.getString(R.string.to_goal, "${metric.formatValue(diff)}$unit")
                            diff < 0 -> context.getString(R.string.over_goal, "${metric.formatValue(-diff)}$unit")
                            else -> context.getString(R.string.balance_reached)
                        }
                        caption = dayCaption
                    }
                    else -> {
                        // The unit rides with the number, as LATEST metrics' headlines do, so the
                        // caption (shown in capitals) is only the day: it used to read "TODAY, G".
                        headline = "${metric.formatValue(points.last().value)} $unit"
                        caption = dayCaption
                    }
                }
                // Today is still under way when it's the day shown, so it would drag the average
                // down every morning: average the finished days only (the total still counts it).
                val finished = if (dateOffset == 0 && values.size > 1) values.dropLast(1) else values
                stats = listOf(
                    context.getString(R.string.daily_avg) to "${metric.formatValue(finished.average().toFloat())} $unit",
                    context.getString(R.string.highest_day) to "${metric.formatValue(values.max())} $unit",
                    context.getString(R.string.seven_day_total) to "${metric.formatValue(values.sum())} $unit",
                )
            } else {
                headline = "${metric.formatValue(points.last().value)} $unit"
                caption = context.getString(R.string.latest_comma, dayFmt.format(points.last().time.atZone(zone)))
                stats = listOf(
                    context.getString(R.string.average) to "${metric.formatValue(values.average().toFloat())} $unit",
                    context.getString(R.string.min) to "${metric.formatValue(values.min())} $unit",
                    context.getString(R.string.max) to "${metric.formatValue(values.max())} $unit",
                )
            }
            val recent = points.takeLast(20).reversed().map {
                RecordRow(
                    primary = "${metric.formatValue(it.value)} $unit",
                    // A daily total's time is just the day's start ("0:00"), so name the day instead.
                    secondary = if (metric.kind == MetricKind.DAILY_TOTAL) {
                        "${dowFmt.format(it.time.atZone(zone))}, ${dayFmt.format(it.time.atZone(zone))}"
                    } else {
                        dayMonthTime(it.time)
                    },
                    startTime = it.time
                )
            }

            val todaySections = if (metric == Metric.FOOD) {
                val baseDate = LocalDate.now().minusDays(dateOffset.toLong())
                val start = baseDate.atStartOfDay(zone).toInstant()
                val end = if (dateOffset == 0) Instant.now() else baseDate.atTime(LocalTime.MAX).atZone(zone).toInstant()
                val records = read(NutritionRecord::class, start, end).filterIsInstance<NutritionRecord>()
                val morning = context.getString(R.string.morning)
                val day = context.getString(R.string.day)
                val night = context.getString(R.string.night)

                val grouped = records.groupBy { r ->
                    val hour = r.startTime.atZone(zone).hour
                    when (hour) {
                        in 5..11 -> morning
                        in 12..17 -> day
                        else -> night
                    }
                }

                val defaultOrder = listOf(morning, day, night)
                val sortedOrder = if (dateOffset == 0) {
                    val currentHour = LocalTime.now(zone).hour
                    val currentCategory = when (currentHour) {
                        in 5..11 -> morning
                        in 12..17 -> day
                        else -> night
                    }
                    val idx = defaultOrder.indexOf(currentCategory)
                    if (idx != -1) defaultOrder.drop(idx) + defaultOrder.take(idx) else defaultOrder
                } else {
                    defaultOrder
                }

                sortedOrder.mapNotNull { section ->
                    grouped[section]?.let { recs ->
                        section to recs.sortedByDescending { it.startTime }.map { r ->
                            val name = r.name ?: context.getString(R.string.unknown_food)
                            val kcal = r.energy?.inKilocalories ?: 0.0
                            val time = timeFmt.format(r.startTime.atZone(zone))

                            val macros = mutableListOf<String>()
                            r.protein?.let { macros.add("${context.getString(R.string.metric_protein)}: ${formatNumber(it.inGrams)}${context.getString(R.string.unit_g)}") }
                            r.totalCarbohydrate?.let { macros.add("${context.getString(R.string.metric_carbs)}: ${formatNumber(it.inGrams)}${context.getString(R.string.unit_g)}") }
                            r.dietaryFiber?.let { macros.add("${context.getString(Metric.FIBER.titleResFor(context.resources.configuration.locales))}: ${formatNumber(it.inGrams)}${context.getString(R.string.unit_g)}") }
                            r.totalFat?.let { macros.add("${context.getString(R.string.metric_fat)}: ${formatNumber(it.inGrams)}${context.getString(R.string.unit_g)}") }
                            r.saturatedFat?.let { macros.add("${context.getString(R.string.metric_saturated_fat)}: ${formatNumber(it.inGrams)}${context.getString(R.string.unit_g)}") }
                            r.sugar?.let { macros.add("${context.getString(R.string.metric_sugar)}: ${formatNumber(it.inGrams)}${context.getString(R.string.unit_g)}") }
                            r.sodium?.let { macros.add("${context.getString(R.string.metric_sodium)}: ${formatNumber(it.inMilligrams)}${context.getString(R.string.unit_mg)}") }
                            val tertiary = macros.joinToString("\n• ").takeIf { it.isNotEmpty() }

                            val nutrients = extractNutrients(r)
                            val accentColor = Metric.computeFoodAccentColor(
                                kcal = kcal,
                                protein = nutrients.protein,
                                carbs = nutrients.carbs,
                                fat = nutrients.fat,
                                sugar = nutrients.sugar ?: 0.0,
                                sodium = nutrients.sodium ?: 0.0
                            )

                            RecordRow(
                                primary = name,
                                secondary = "${formatNumber(kcal)} ${context.getString(R.string.unit_kcal)} • $time",
                                tertiary = tertiary,
                                id = r.metadata.id,
                                isEditable = r.metadata.dataOrigin.packageName == context.packageName,
                                startTime = r.startTime,
                                accentColor = accentColor,
                                nutrients = nutrients
                            )
                        }
                    }
                }
            } else emptyList()

            MetricDetail(metric, headline, caption, points, stats, recent, todaySections, goal = goal, isGoalEditable = isGoalEditable, unitRes = unitRes)
        }.getOrElse {
            val msg = if (isGranted(metric)) context.getString(R.string.error_reading_data) else context.getString(R.string.permission_not_granted)
            MetricDetail(metric, "-", msg, emptyList(), emptyList(), emptyList(), emptyList(), goal = goal, isGoalEditable = isGoalEditable, unitRes = unitRes)
        }
    }

    // ---- Public series for summary ----------------------------------------------------------

    /**
     * Daily totals over [days] for a [MetricKind.DAILY_TOTAL] metric; empty otherwise. With
     * [netCarbs] (Net Carb mode), CARBS is carbs minus fiber.
     */
    suspend fun readDailySeries(metric: Metric, days: Int, dateOffset: Int = 0, netCarbs: Boolean = false): List<SeriesPoint> =
        if (metric.kind == MetricKind.DAILY_TOTAL) series(metric, days, dateOffset, netCarbs) else emptyList()

    /**
     * A daily total's value yesterday from midnight up to this time of day, for comparing a
     * day still under way with yesterday at the same point rather than yesterday's whole day
     * (which made every morning read as "-100% vs yesterday"). Null for LATEST metrics.
     */
    suspend fun readYesterdaySoFar(metric: Metric, netCarbs: Boolean = false): Float? {
        if (metric.kind != MetricKind.DAILY_TOTAL) return null
        return when {
            metric == Metric.CALORIC_BALANCE -> coroutineScope {
                val energy = async { totalSoFarYesterday(Metric.TOTAL_CALORIES) }
                val food = async { totalSoFarYesterday(Metric.FOOD) }
                energy.await() - food.await()
            }
            metric == Metric.CARBS && netCarbs -> coroutineScope {
                // Fiber best effort, as in netCarbsSeries.
                val fiber = async { runCatchingCancellable { totalSoFarYesterday(Metric.FIBER) }.getOrDefault(0f) }
                (totalSoFarYesterday(Metric.CARBS) - fiber.await()).coerceAtLeast(0f)
            }
            else -> totalSoFarYesterday(metric)
        }
    }

    private suspend fun totalSoFarYesterday(metric: Metric): Float {
        val agg = aggregateMetricFor(metric) ?: return 0f
        val now = LocalDateTime.now().minusDays(1)
        val result = client.aggregate(
            AggregateRequest(
                metrics = setOf(agg),
                timeRangeFilter = TimeRangeFilter.between(now.toLocalDate().atStartOfDay(), now),
            )
        )
        return extract(result, metric)
    }

    // ---- Series builders -----------------------------------------------------------------------

    private suspend fun series(
        metric: Metric,
        days: Int,
        dateOffset: Int = 0,
        netCarbs: Boolean = false,
        weightUnit: WeightUnit = WeightUnit.defaultForRegion(),
    ): List<SeriesPoint> =
        when (metric.kind) {
            MetricKind.DAILY_TOTAL -> when {
                metric == Metric.CALORIC_BALANCE -> caloricBalanceSeries(days, dateOffset)
                metric == Metric.CARBS && netCarbs -> netCarbsSeries(days, dateOffset)
                else -> dailyTotalSeries(metric, days, dateOffset)
            }
            MetricKind.LATEST -> latestSeries(metric, days, dateOffset, weightUnit)
        }

    /**
     * Carbs minus fiber per day, never below zero. Fiber is best effort, as on the dashboard:
     * without it (no grant, or a failed read) days count no fiber rather than losing the carbs.
     */
    private suspend fun netCarbsSeries(days: Int, dateOffset: Int = 0): List<SeriesPoint> = coroutineScope {
        val fiberDeferred = async {
            runCatchingCancellable { dailyTotalSeries(Metric.FIBER, days, dateOffset) }.getOrDefault(emptyList())
        }
        val carbs = dailyTotalSeries(Metric.CARBS, days, dateOffset)
        val fiber = fiberDeferred.await()
        // Both series run over the same days, index for index.
        carbs.mapIndexed { i, p -> p.copy(value = (p.value - (fiber.getOrNull(i)?.value ?: 0f)).coerceAtLeast(0f)) }
    }

    private suspend fun caloricBalanceSeries(days: Int, dateOffset: Int = 0): List<SeriesPoint> = coroutineScope {
        val energyDeferred = async { dailyTotalSeries(Metric.TOTAL_CALORIES, days, dateOffset) }
        val foodDeferred = async { dailyTotalSeries(Metric.FOOD, days, dateOffset) }
        val energy = energyDeferred.await()
        val food = foodDeferred.await()
        if (energy.isEmpty() && food.isEmpty()) return@coroutineScope emptyList()

        (0 until days).map { i ->
            val date = LocalDate.now().minusDays(dateOffset.toLong()).minusDays((days - 1 - i).toLong())
            val label = dowFmt.format(date)
            val eVal = energy.getOrNull(i)?.value ?: 0f
            val fVal = food.getOrNull(i)?.value ?: 0f
            SeriesPoint(date.atStartOfDay(zone).toInstant(), eVal - fVal, label)
        }.let { pts -> if (pts.all { it.value == 0f }) emptyList() else pts }
    }

    // Use the dashboard’s actual burn buckets, including synced records. Keep missing
    // days distinct from a measured zero and never project the rest of today.
    suspend fun readFastingBurn(firstDay: LocalDate, until: LocalDateTime): Map<LocalDate, Double> =
        dailyAggregates(TotalCaloriesBurnedRecord.ENERGY_TOTAL, firstDay.atStartOfDay(), until)
            .associate { it.startTime.toLocalDate() to
                (it.result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0) }

    private suspend fun dailyAggregates(agg: AggregateMetric<*>, start: LocalDateTime, end: LocalDateTime) =
        client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(
                metrics = setOf(agg),
                timeRangeFilter = TimeRangeFilter.between(start, end),
                timeRangeSlicer = Period.ofDays(1),
            )
        )

    private suspend fun dailyTotalSeries(metric: Metric, days: Int, dateOffset: Int = 0): List<SeriesPoint> {
        val agg = aggregateMetricFor(metric) ?: return emptyList()
        val baseDate = LocalDate.now().minusDays(dateOffset.toLong())
        val start = baseDate.minusDays((days - 1).toLong()).atStartOfDay()
        val end = if (dateOffset == 0) LocalDateTime.now() else baseDate.atTime(LocalTime.MAX)
        val byDate = dailyAggregates(agg, start, end).associateBy(
            { it.startTime.toLocalDate() }, { extract(it.result, metric) }
        )
        return (0 until days).map { i ->
            val date = baseDate.minusDays((days - 1 - i).toLong())
            val instant = date.atStartOfDay(zone).toInstant()
            SeriesPoint(instant, byDate[date] ?: 0f, dowFmt.format(date))
        }.let { pts ->
            if (pts.all { it.value == 0f } && byDate.isEmpty()) emptyList() else pts
        }
    }

    private suspend fun latestSeries(
        metric: Metric,
        days: Int,
        dateOffset: Int = 0,
        weightUnit: WeightUnit = WeightUnit.defaultForRegion(),
    ): List<SeriesPoint> {
        val baseDate = LocalDate.now().minusDays(dateOffset.toLong())
        val start = baseDate.minusDays((days - 1).toLong()).atStartOfDay(zone).toInstant()
        val end = if (dateOffset == 0) Instant.now() else baseDate.atTime(LocalTime.MAX).atZone(zone).toInstant()
        val records = read(recordClass(metric), start, end)
        return records.mapNotNull { r ->
            val t = recordTime(r) ?: return@mapNotNull null
            val v = latestValue(metric, r, weightUnit) ?: return@mapNotNull null
            SeriesPoint(t, v, shortDateFmt.format(t.atZone(zone)))
        }.sortedBy { it.time }
    }

    // ---- Low-level reads -----------------------------------------------------------------------

    suspend fun readMealEnergy(start: Instant, end: Instant): List<MealEnergy> =
        read(NutritionRecord::class, start, end).mapNotNull { record ->
            val meal = record as NutritionRecord
            meal.energy?.let { MealEnergy(meal.startTime, it.inKilocalories) }
        }

    /** Every food log on [date] (a whole local day). */
    suspend fun readNutritionOn(date: LocalDate): List<NutritionRecord> {
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        return read(NutritionRecord::class, start, end).filterIsInstance<NutritionRecord>()
    }

    suspend fun readTodayNutrition(): List<NutritionRecord> {
        val start = LocalDate.now().atStartOfDay(zone).toInstant()
        val end = Instant.now()
        return read(NutritionRecord::class, start, end).filterIsInstance<NutritionRecord>()
    }

    /**
     * Reads every page. HC caps each response (1000 records by default), so reading only the
     * first page silently truncates busy ranges, e.g. a multi-day series of frequent food logs.
     */
    private suspend fun read(type: KClass<out Record>, start: Instant, end: Instant): List<Record> {
        val out = mutableListOf<Record>()
        var pageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = type,
                    timeRangeFilter = TimeRangeFilter.between(start, end),
                    pageToken = pageToken,
                )
            )
            out += response.records
            pageToken = response.pageToken
        } while (!pageToken.isNullOrEmpty())
        return out
    }

    /** A food name without the weight or volume suffix [writeNutrition] appends. */
    private fun cleanFoodName(name: String): String = name.replace(SERVING_SUFFIX, "").trim()

    private fun recordTime(r: Record): Instant? = when (r) {
        is NutritionRecord -> r.startTime
        is TotalCaloriesBurnedRecord -> r.startTime
        is WeightRecord -> r.time
        else -> null
    }

    private fun latestValue(metric: Metric, r: Record, weightUnit: WeightUnit = WeightUnit.defaultForRegion()): Float? = when (metric) {
        Metric.TOTAL_CALORIES -> (r as? TotalCaloriesBurnedRecord)?.energy?.inKilocalories?.toFloat()
        Metric.FOOD -> (r as? NutritionRecord)?.energy?.inKilocalories?.toFloat()
        Metric.FIBER -> (r as? NutritionRecord)?.dietaryFiber?.inGrams?.toFloat()
        Metric.CARBS -> (r as? NutritionRecord)?.totalCarbohydrate?.inGrams?.toFloat()
        Metric.PROTEIN -> (r as? NutritionRecord)?.protein?.inGrams?.toFloat()
        Metric.FAT -> (r as? NutritionRecord)?.totalFat?.inGrams?.toFloat()
        Metric.SATURATED_FAT -> (r as? NutritionRecord)?.saturatedFat?.inGrams?.toFloat()
        Metric.SODIUM -> (r as? NutritionRecord)?.sodium?.inMilligrams?.toFloat()
        Metric.SUGAR -> (r as? NutritionRecord)?.sugar?.inGrams?.toFloat()
        Metric.WEIGHT -> (r as? WeightRecord)?.weight?.let {
            if (weightUnit == WeightUnit.LB) it.inPounds else it.inKilograms
        }?.toFloat()
        else -> null
    }

    // ---- Catalog glue --------------------------------------------------------------------------

    private fun recordClass(metric: Metric): KClass<out Record> = when (metric) {
        Metric.TOTAL_CALORIES -> TotalCaloriesBurnedRecord::class
        Metric.CALORIC_BALANCE -> TotalCaloriesBurnedRecord::class // Derived, but need a class for permissions set
        Metric.WEIGHT -> WeightRecord::class
        Metric.FOOD,
        Metric.FIBER,
        Metric.CARBS,
        Metric.PROTEIN,
        Metric.FAT,
        Metric.SATURATED_FAT,
        Metric.SODIUM,
        Metric.SUGAR -> NutritionRecord::class
    }

    private fun aggregateMetricFor(metric: Metric) = when (metric) {
        Metric.TOTAL_CALORIES -> TotalCaloriesBurnedRecord.ENERGY_TOTAL
        Metric.FOOD -> NutritionRecord.ENERGY_TOTAL
        Metric.FIBER -> NutritionRecord.DIETARY_FIBER_TOTAL
        Metric.CARBS -> NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL
        Metric.PROTEIN -> NutritionRecord.PROTEIN_TOTAL
        Metric.FAT -> NutritionRecord.TOTAL_FAT_TOTAL
        Metric.SATURATED_FAT -> NutritionRecord.SATURATED_FAT_TOTAL
        Metric.SODIUM -> NutritionRecord.SODIUM_TOTAL
        Metric.SUGAR -> NutritionRecord.SUGAR_TOTAL
        else -> null
    }

    private fun extract(result: androidx.health.connect.client.aggregate.AggregationResult, metric: Metric): Float =
        when (metric) {
            Metric.TOTAL_CALORIES -> (result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0).toFloat()
            Metric.FOOD -> (result[NutritionRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0).toFloat()
            Metric.FIBER -> (result[NutritionRecord.DIETARY_FIBER_TOTAL]?.inGrams ?: 0.0).toFloat()
            Metric.CARBS -> (result[NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL]?.inGrams ?: 0.0).toFloat()
            Metric.PROTEIN -> (result[NutritionRecord.PROTEIN_TOTAL]?.inGrams ?: 0.0).toFloat()
            Metric.FAT -> (result[NutritionRecord.TOTAL_FAT_TOTAL]?.inGrams ?: 0.0).toFloat()
            Metric.SATURATED_FAT -> (result[NutritionRecord.SATURATED_FAT_TOTAL]?.inGrams ?: 0.0).toFloat()
            Metric.SODIUM -> (result[NutritionRecord.SODIUM_TOTAL]?.inMilligrams ?: 0.0).toFloat()
            Metric.SUGAR -> (result[NutritionRecord.SUGAR_TOTAL]?.inGrams ?: 0.0).toFloat()
            else -> 0f
        }

    private fun dayMonthTime(t: Instant): String {
        val z = t.atZone(zone)
        return "${dayFmt.format(z)}, ${timeFmt.format(z)}"
    }

    companion object {
        /**
         * Finished days whose burn sets today's projected burn: the rest of the week Insights
         * reads (7 days with today), so it projects from the same days and shows the same goal.
         */
        const val BurnHistoryDays = 6

        /**
         * Today's energy burn for the food goal, from daily burns oldest to newest ending with
         * today's so far: the greater of the burn so far and the finished days' average (days
         * with a burn only). Burn so far alone was below the deficit until the afternoon, so the
         * goal read 0 kcal all morning and every bite counted as "over".
         */
        fun projectedDayBurn(burns: List<Float>): Float {
            val soFar = burns.lastOrNull() ?: return 0f
            val typical = burns.dropLast(1).filter { it > 0f }.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f
            return maxOf(soFar, typical)
        }

        // Reading from a background context (widgets, WorkManager) is blocked by Health Connect
        // without this. Older-than-30-days reads need the history permission.
        const val PERMISSION_READ_IN_BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
        const val PERMISSION_READ_HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY"

        /** How often the changes feed is polled for cross-app writes while the app is open. */
        private const val CHANGE_POLL_SECONDS = 30L

        /**
         * Health Connect's permission screen for one app, or null where a third-party app can't
         * open it. From Android 14 (API 34) HC is part of the platform and that screen requires the
         * system-only GRANT_RUNTIME_PERMISSIONS, so launching it always fails; before that HC is a
         * separate APK that answers the `androidx.health.ACTION_*` intent.
         */
        fun managePermissionsIntent(packageName: String): Intent? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                null
            } else {
                Intent("androidx.health.ACTION_MANAGE_HEALTH_PERMISSIONS")
                    .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
            }

        /** HC's home screen. The client constant resolves to the right action per API level. */
        fun settingsIntent(): Intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)

        private val SERVING_SUFFIX = "\\s*\\(\\d+(?:g|ml)\\)".toRegex()
    }
}
