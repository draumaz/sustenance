package xyz.draumaz.sustenance.ui.summary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.GoalCatalog
import xyz.draumaz.sustenance.data.GoalsRepository
import xyz.draumaz.sustenance.data.HealthConnectManager
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.SeriesPoint
import xyz.draumaz.sustenance.data.SettingsRepository
import xyz.draumaz.sustenance.data.WeeklyStat
import xyz.draumaz.sustenance.data.formatValue
import xyz.draumaz.sustenance.util.AiAnalyzers
import xyz.draumaz.sustenance.util.AiProviders
import xyz.draumaz.sustenance.util.GeminiErrorKind
import xyz.draumaz.sustenance.util.GeminiQuotaException
import xyz.draumaz.sustenance.util.ProviderQuotaException
import xyz.draumaz.sustenance.util.geminiErrorKind
import xyz.draumaz.sustenance.util.runCatchingCancellable
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import java.util.Locale
import java.time.LocalDate
import androidx.health.connect.client.records.NutritionRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class InsightsState(
    val loading: Boolean = true,
    val stats: List<WeeklyStat> = emptyList(),
    /** Net Carb mode: the carb stat is carbs minus fiber, and is titled so. */
    val netCarbs: Boolean = false,
)

class InsightsViewModel(
    private val manager: HealthConnectManager,
    private val goalsRepo: GoalsRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    // Raw daily series per metric (null until first load completes).
    private val series = MutableStateFlow<Map<Metric, List<SeriesPoint>>?>(null)
    /**
     * Each metric's total yesterday up to this time of day, the "vs yesterday" baseline while
     * today is under way (see WeeklyStat.yesterdaySoFarValue).
     */
    private val yesterdaySoFar = MutableStateFlow<Map<Metric, Float>>(emptyMap())
    /** The Net Carb mode [series] was read in, so the stats never mix one mode's carbs with the other's title. */
    private val seriesNetCarbs = MutableStateFlow(false)
    private data class NutritionDay(
        val date: LocalDate,
        val today: List<NutritionRecord>,
        val yesterday: List<NutritionRecord>,
    )
    // Null until the read completes, or if access to nutrition has been revoked.
    private val nutrition = MutableStateFlow<NutritionDay?>(null)

    private val _refreshing = MutableStateFlow(value = false)
    val refreshing = _refreshing.asStateFlow()

    val state = combine(series, seriesNetCarbs, nutrition, goalsRepo.goals, yesterdaySoFar) { seriesByMetric, netCarbs, day, goals, soFar ->
        val logs = day?.today.orEmpty()
        if (seriesByMetric == null) {
            InsightsState(loading = true)
        } else {
            val stats = GoalCatalog.metrics.mapNotNull { metric ->
                val pts = seriesByMetric[metric]
                if (pts.isNullOrEmpty()) return@mapNotNull null
                
                val today = pts.last().value
                val yesterday = if (pts.size >= 2) pts[pts.size - 2].value else 0f
                
                var goal = goals[metric] ?: GoalCatalog.defaults.getValue(metric)
                if (metric == Metric.FOOD) {
                    val deficitAmount = goals[Metric.CALORIC_BALANCE] ?: 0f
                    if (deficitAmount > 0) {
                        // Projected as on the dashboard, so both show the same food goal.
                        val energyToday = HealthConnectManager.projectedDayBurn(
                            seriesByMetric[Metric.TOTAL_CALORIES]?.map { it.value }.orEmpty()
                        )
                        if (energyToday > 0) {
                            goal = (energyToday - deficitAmount).coerceAtLeast(0f)
                        }
                    }
                }

                val currentVal = if (metric == Metric.CALORIC_BALANCE) today.coerceAtLeast(0f) else today
                val insight = when {
                    goal <= 0f -> null
                    currentVal > goal -> {
                        val biggestOffender = logs.maxByOrNull { log ->
                            when (metric) {
                                Metric.FOOD, Metric.TOTAL_CALORIES -> log.energy?.inKilocalories ?: 0.0
                                Metric.PROTEIN -> log.protein?.inGrams ?: 0.0
                                Metric.CARBS -> carbsOf(log, netCarbs)
                                Metric.FAT -> log.totalFat?.inGrams ?: 0.0
                                Metric.FIBER -> log.dietaryFiber?.inGrams ?: 0.0
                                Metric.SATURATED_FAT -> log.saturatedFat?.inGrams ?: 0.0
                                Metric.SODIUM -> log.sodium?.inMilligrams ?: 0.0
                                Metric.SUGAR -> log.sugar?.inGrams ?: 0.0
                                else -> 0.0
                            }
                        }
                        if (biggestOffender != null) {
                            val offenderVal = when (metric) {
                                Metric.FOOD, Metric.TOTAL_CALORIES -> biggestOffender.energy?.inKilocalories ?: 0.0
                                Metric.PROTEIN -> biggestOffender.protein?.inGrams ?: 0.0
                                Metric.CARBS -> carbsOf(biggestOffender, netCarbs)
                                Metric.FAT -> biggestOffender.totalFat?.inGrams ?: 0.0
                                Metric.FIBER -> biggestOffender.dietaryFiber?.inGrams ?: 0.0
                                Metric.SATURATED_FAT -> biggestOffender.saturatedFat?.inGrams ?: 0.0
                                Metric.SODIUM -> biggestOffender.sodium?.inMilligrams ?: 0.0
                                Metric.SUGAR -> biggestOffender.sugar?.inGrams ?: 0.0
                                else -> 0.0
                            }
                            val foodName = biggestOffender.name ?: manager.context.getString(R.string.unknown_food)
                            val unit = manager.context.getString(metric.unitRes)
                            manager.context.getString(
                                R.string.insight_over_goal,
                                foodName,
                                "${metric.formatValue(offenderVal.toFloat())} $unit",
                            )
                        } else null
                    }
                    currentVal > 0 -> manager.context.getString(R.string.insight_good_job)
                    else -> null
                }

                WeeklyStat(
                    metric = metric,
                    perDay = pts.takeLast(7),
                    todayValue = today,
                    yesterdayValue = yesterday,
                    yesterdaySoFarValue = soFar[metric],
                    goal = goal,
                    insight = insight
                )
            }
            InsightsState(loading = false, stats = stats, netCarbs = netCarbs)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsState())

    private val cache = DaySummaryCache(manager.context)
    private var refreshDate = LocalDate.now()
    private val result = MutableStateFlow<DaySummaryState?>(null)

    /** Provider, key and model when AI features are on with a key set; null hides the summary. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val aiConfig = settings.aiProvider.flatMapLatest { providerId ->
        // The key and model flows belong to the selected provider, so they're re-collected
        // whenever the user switches provider in Settings.
        combine(settings.apiKeyEnabled, settings.apiKeyFor(providerId), settings.modelFor(providerId)) {
            enabled, key, model ->
            val supported = AiProviders.ALL.any { it.id == providerId }
            if (supported && enabled && key.isNotBlank() && model.isNotBlank()) {
                AiConfig(providerId, key.trim(), model.trim())
            } else null
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private data class AiConfig(val providerId: String, val key: String, val model: String)

    // Refreshes can change button availability. Only generateSummary sends a report.
    val summary = combine(state, nutrition, aiConfig, result) { stats, day, config, current ->
        when {
            config == null || day == null || day.date != LocalDate.now() -> DaySummaryState.Hidden
            current is DaySummaryState.Ready -> current
            stats.loading || (day.today.isEmpty() && day.yesterday.isEmpty()) -> DaySummaryState.Hidden
            else -> current ?: DaySummaryState.Available(yesterday = day.today.isEmpty())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DaySummaryState.Hidden)

    init {
        // The first value loads the screen; a later one is Net Carb mode toggled in Settings
        // while this screen's view model lives on in the back stack.
        viewModelScope.launch {
            settings.ketoMode.distinctUntilChanged().collect { refresh(showIndicator = false) }
        }
    }

    fun generateSummary() {
        val day = nutrition.value ?: return
        if (day.date != LocalDate.now()) {
            refresh(showIndicator = false)
            return
        }
        if (result.value is DaySummaryState.Loading || result.value is DaySummaryState.Ready) return
        val config = aiConfig.value ?: return
        val stats = state.value
        if (stats.loading) return
        val yesterday = day.today.isEmpty()
        val logs = if (yesterday) day.yesterday else day.today
        if (logs.isEmpty()) return

        val loading = DaySummaryState.Loading(yesterday)
        result.value = loading
        viewModelScope.launch {
            val response = runCatchingCancellable {
                cache.generate(day.date, yesterday) {
                    val deficit = goalsRepo.goals.first()[Metric.CALORIC_BALANCE] ?: 0f
                    val facts = if (yesterday) yesterdayFacts(stats.stats, deficit) else todayFacts(stats.stats)
                    val report = checkNotNull(buildDayReport(facts, logs, deficit > 0f, yesterday, stats.netCarbs))
                    val language = manager.context.resources.configuration.locales[0].getDisplayLanguage(Locale.ENGLISH)
                    val now = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm", Locale.US))
                    val analyzer = checkNotNull(AiAnalyzers.forProvider(config.providerId, config.key, config.model))
                    analyzer.summarizeDay(
                        if (yesterday) report else "Local time now: $now (the day may not be over).\n\n$report",
                        language,
                        finishedDay = yesterday,
                    ).getOrThrow()
                }
            }
            if (result.value !== loading) return@launch
            if (day.date != LocalDate.now()) {
                refresh(showIndicator = false)
                return@launch
            }
            result.value = response.getOrElse { error ->
                DaySummaryState.Failed(
                    when {
                        error is GeminiQuotaException -> R.string.gemini_quota_reached
                        error is ProviderQuotaException -> R.string.provider_quota_reached
                        error.geminiErrorKind() == GeminiErrorKind.BUSY -> R.string.gemini_model_busy
                        else -> R.string.insights_summary_failed
                    }
                )
            }
        }
    }

    fun refresh(showIndicator: Boolean = true) {
        val date = LocalDate.now()
        if (refreshDate != date) {
            refreshDate = date
            nutrition.value = null
            result.value = null
        }
        if (result.value !is DaySummaryState.Ready) cache.lookup()?.let { result.value = it }
        viewModelScope.launch {
            if (showIndicator) _refreshing.value = true
            val granted = runCatchingCancellable { manager.grantedPermissions() }.getOrDefault(emptySet())
            val metrics = GoalCatalog.metrics.filter { manager.permissionFor(it) in granted }
            val netCarbs = settings.ketoMode.first()
            val (seriesMap, soFarMap) = coroutineScope {
                val seriesJob = metrics.map { metric ->
                    async { metric to runCatchingCancellable { manager.readDailySeries(metric, 7, netCarbs = netCarbs) }.getOrDefault(emptyList()) }
                }
                val soFarJob = metrics.map { metric ->
                    async { runCatchingCancellable { manager.readYesterdaySoFar(metric, netCarbs) }.getOrNull()?.let { metric to it } }
                }
                seriesJob.awaitAll().toMap() to soFarJob.awaitAll().filterNotNull().toMap()
            }
            val day = if (manager.permissionFor(Metric.FOOD) in granted) {
                val today = runCatchingCancellable { manager.readTodayNutrition() }.getOrDefault(emptyList())
                val yesterday = if (today.isEmpty()) {
                    runCatchingCancellable { manager.readNutritionOn(date.minusDays(1)) }.getOrDefault(emptyList())
                } else emptyList()
                NutritionDay(date, today, yesterday)
            } else null
            if (date != refreshDate) return@launch
            nutrition.value = day
            seriesNetCarbs.value = netCarbs
            yesterdaySoFar.value = soFarMap
            series.value = seriesMap

            if (showIndicator) delay(500.milliseconds)
            _refreshing.value = false
        }
    }

    fun setGoal(metric: Metric, value: Float) {
        viewModelScope.launch { goalsRepo.setGoal(metric, value) }
    }

    companion object {
        /** A log's carbs, net of its fiber in Net Carb mode, to match the carb stat. */
        private fun carbsOf(log: NutritionRecord, netCarbs: Boolean): Double {
            val carbs = log.totalCarbohydrate?.inGrams ?: 0.0
            return if (netCarbs) (carbs - (log.dietaryFiber?.inGrams ?: 0.0)).coerceAtLeast(0.0) else carbs
        }

        fun factory(manager: HealthConnectManager, goalsRepo: GoalsRepository, settings: SettingsRepository) = viewModelFactory {
            initializer { InsightsViewModel(manager, goalsRepo, settings) }
        }
    }
}
