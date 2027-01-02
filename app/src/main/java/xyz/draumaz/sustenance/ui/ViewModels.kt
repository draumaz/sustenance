package xyz.draumaz.sustenance.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import xyz.draumaz.sustenance.data.BingeCheckMode
import xyz.draumaz.sustenance.data.FastingStretch
import xyz.draumaz.sustenance.data.GoalsRepository
import xyz.draumaz.sustenance.data.HealthConnectManager
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.MetricDetail
import xyz.draumaz.sustenance.data.MetricSummary
import xyz.draumaz.sustenance.data.SettingsRepository
import xyz.draumaz.sustenance.data.VerificationStatus
import xyz.draumaz.sustenance.data.WeightUnit
import xyz.draumaz.sustenance.notifications.CaloricBalanceNotificationScheduler
import xyz.draumaz.sustenance.notifications.FastingNotificationScheduler
import xyz.draumaz.sustenance.util.AiProviders
import xyz.draumaz.sustenance.util.GeminiManager
import xyz.draumaz.sustenance.widget.WidgetUpdateWorker
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel

class DashboardViewModel(
    application: Application,
    private val manager: HealthConnectManager,
    private val goalsRepo: GoalsRepository,
    private val settingsRepo: SettingsRepository,
) : AndroidViewModel(application) {
    private val _summariesMap = MutableStateFlow<Map<Int, List<MetricSummary>>>(
        mapOf(0 to (settingsRepo.getCachedDashboardSummaries() ?: manager.initialSummaries()))
    )
    val summariesMap = _summariesMap.asStateFlow()

    private val _longestFastingMap = MutableStateFlow<Map<Int, FastingStretch?>>(emptyMap())
    val longestFastingMap = _longestFastingMap.asStateFlow()

    private val _dateOffset = MutableStateFlow(0)
    val dateOffset = _dateOffset.asStateFlow()

    private data class TodayCaloricBalance(
        val date: LocalDate,
        val balance: Float,
        val food: Float,
    )

    private val _lastLogTime = MutableStateFlow<java.time.Instant?>(settingsRepo.getCachedLastLogTime())
    val lastLogTime = _lastLogTime.asStateFlow()

    // Intentionally not seeded from cache so stale values can never trigger a notification on launch.
    private val _todayBalance = MutableStateFlow<TodayCaloricBalance?>(null)

    val lastLogTimerEnabled = settingsRepo.lastLogTimerEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val fastBreakingCalories = settingsRepo.fastBreakingCalories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val fastingGoalHours = settingsRepo.fastingGoalHours
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 16f)

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    // Declared before init: the collectors started there call refresh() immediately.
    private val refreshJobs = mutableMapOf<Int, Job>()

    init {
        viewModelScope.launch {
            combine(goalsRepo.goals, goalsRepo.weightGoalStartKg, settingsRepo.ketoMode, settingsRepo.weightUnit) { goals, _, isKeto, _ ->
                goals to isKeto
            }.collect { (goals, isKeto) ->
                if (_summariesMap.value[0]?.all { it.value == "-" } == true) {
                    _summariesMap.value = _summariesMap.value + (0 to manager.initialSummaries(goals, isKeto))
                }
                refresh(showIndicator = false)
            }
        }
        viewModelScope.launch {
            _dateOffset.collect { offset ->
                if (!_summariesMap.value.containsKey(offset)) {
                    refresh(showIndicator = false)
                }
            }
        }
        viewModelScope.launch {
            manager.changes.collect {
                refresh(showIndicator = false)
            }
        }
        viewModelScope.launch {
            fastBreakingCalories.collect {
                refresh(showIndicator = false)
            }
        }
        viewModelScope.launch {
            combine(
                settingsRepo.fastingNotificationsEnabled,
                _lastLogTime,
                fastingGoalHours,
                settingsRepo.lastFastingNotificationTime
            ) { enabled, lastLog, goal, lastNotified ->
                FastingNotificationScheduler.apply(getApplication(), enabled, lastLog, goal, lastNotified)
            }.collect { }
        }
        viewModelScope.launch {
            combine(
                settingsRepo.caloricBalanceNotificationsEnabled,
                _todayBalance,
                goalsRepo.goals,
                settingsRepo.lastCaloricBalanceNotificationDate
            ) { enabled, snapshot, goals, lastNotifiedDate ->
                val today = LocalDate.now()
                val fresh = snapshot?.takeIf { it.date == today }
                CaloricBalanceNotificationScheduler.apply(
                    context = getApplication(),
                    enabled = enabled,
                    todayBalance = fresh?.balance,
                    todayFood = fresh?.food,
                    balanceGoal = goals[Metric.CALORIC_BALANCE] ?: 0f,
                    lastNotifiedDate = lastNotifiedDate,
                    today = today,
                )
            }.collect { }
        }
    }

    fun moveBack() {
        _dateOffset.value++
    }

    fun resetOffset() {
        _dateOffset.value = 0
    }

    /** Shows the day [offset] days before today (a day picked from a detail's records). */
    fun setOffset(offset: Int) {
        _dateOffset.value = offset.coerceAtLeast(0)
    }

    fun preload(offset: Int) {
        if (_summariesMap.value.containsKey(offset) || offset < 0) return
        viewModelScope.launch {
            val goals = goalsRepo.goals.first()
            val isKeto = settingsRepo.ketoMode.first()
            _summariesMap.value = _summariesMap.value + (offset to manager.initialSummaries(goals, isKeto))
            fetchForOffset(offset)
        }
    }

    private suspend fun fetchForOffset(offset: Int) = coroutineScope {
        val goals = goalsRepo.goals.first()
        val weightGoalStartKg = goalsRepo.weightGoalStartKg.first()
        val isKeto = settingsRepo.ketoMode.first()
        val weightUnit = settingsRepo.weightUnit.first()
        
        val foodGoal = manager.foodGoalForBalance(goals[Metric.CALORIC_BALANCE] ?: 0f, offset)
        val finalGoals = if (foodGoal != null) goals + (Metric.FOOD to foodGoal) else goals
        val dataDeferred = async { manager.readDashboard(finalGoals, isKeto, offset, weightUnit, weightGoalStartKg) }
        val threshold = settingsRepo.fastBreakingCalories.first().toDouble()
        if (offset == 0) {
            val lastLogDeferred = async { manager.readLastFoodLogTime(threshold) }
            val data = dataDeferred.await()
            _summariesMap.value = _summariesMap.value + (offset to data)
            settingsRepo.saveCachedDashboardSummaries(data)
            val balanceSummary = data.find { it.metric == Metric.CALORIC_BALANCE }
            val foodSummary = data.find { it.metric == Metric.FOOD }
            if (balanceSummary?.hasData == true && foodSummary?.hasData == true) {
                _todayBalance.value = TodayCaloricBalance(
                    date = LocalDate.now(),
                    balance = balanceSummary.spark.lastOrNull() ?: 0f,
                    food = foodSummary.spark.lastOrNull() ?: 0f,
                )
            } else if (balanceSummary?.granted == true && foodSummary?.granted == true && foodSummary.hasData == false) {
                _todayBalance.value = null
            }
            val lastLog = lastLogDeferred.await()
            _lastLogTime.value = lastLog
            settingsRepo.saveCachedLastLogTime(lastLog)
            WidgetUpdateWorker.enqueue(getApplication())
        } else {
            val stretchDeferred = async { manager.readLongestFastingStretch(offset, threshold) }
            _summariesMap.value = _summariesMap.value + (offset to dataDeferred.await())
            val stretch = stretchDeferred.await()
            _longestFastingMap.value = _longestFastingMap.value + (offset to stretch)
        }
    }

    // Several sources (goals, settings, Health Connect changes) trigger refreshes, often in bursts.
    // Only the latest refresh per day runs, so an older read can't land after (and overwrite) a newer one.
    fun refresh(showIndicator: Boolean = true) {
        val offset = _dateOffset.value
        refreshJobs[offset]?.cancel()
        refreshJobs[offset] = viewModelScope.launch {
            if (showIndicator) _refreshing.value = true
            try {
                // Explicit pull-to-refresh pulls fresh data from the sync server before reading HC.
                if (showIndicator) {
                    (getApplication<Application>() as? xyz.draumaz.sustenance.SustenanceApp)
                        ?.serverSync?.syncNow()
                }
                fetchForOffset(offset)
            } finally {
                _refreshing.value = false
            }
        }
    }

    companion object {
        fun factory(app: Application, manager: HealthConnectManager, goalsRepo: GoalsRepository, settingsRepo: SettingsRepository) = viewModelFactory {
            initializer { DashboardViewModel(app, manager, goalsRepo, settingsRepo) }
        }
    }
}

class DetailViewModel(
    private val manager: HealthConnectManager,
    private val goalsRepo: GoalsRepository,
    private val settingsRepo: SettingsRepository,
    private val metric: Metric,
    private val dateOffset: Int = 0,
) : ViewModel() {
    private val _detail = MutableStateFlow<MetricDetail?>(null)
    val detail = _detail.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    /** Net Carb mode, which turns CARBS into carbs minus fiber (title included). */
    val netCarbs = settingsRepo.ketoMode.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Explicit starting weight (in the user's current display unit), or null for auto baseline. */
    val weightGoalStart = combine(goalsRepo.weightGoalStartKg, settingsRepo.weightUnit) { startKg, unit ->
        startKg?.let { unit.fromKg(it) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            combine(goalsRepo.goals, settingsRepo.ketoMode, settingsRepo.weightUnit) { _, _, _ -> }.collect {
                refresh(showIndicator = false)
            }
        }
        viewModelScope.launch {
            manager.changes.collect {
                refresh(showIndicator = false)
            }
        }
    }

    private var refreshJob: Job? = null

    // Goal and Health Connect changes can trigger refreshes in bursts; only the latest one runs,
    // so an older read can't land after (and overwrite) a newer one.
    fun refresh(showIndicator: Boolean = true) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            if (showIndicator) _refreshing.value = true
            try {
                val goals = goalsRepo.goals.first()
                val caloricBalanceGoal = goals[Metric.CALORIC_BALANCE] ?: 0f

                val netCarbs = settingsRepo.ketoMode.first()
                val weightUnit = settingsRepo.weightUnit.first()
                val finalGoal = when (metric) {
                    Metric.FOOD -> manager.foodGoalForBalance(caloricBalanceGoal, dateOffset) ?: goals[metric]
                    Metric.WEIGHT -> goals[metric]?.let { weightUnit.fromKg(it) }
                    else -> goals[metric]
                }

                _detail.value = manager.readDetail(metric, finalGoal, caloricBalanceGoal != 0f, dateOffset, netCarbs, weightUnit)
                if (showIndicator) delay(500)
            } finally {
                _refreshing.value = false
            }
        }
    }

    fun setGoal(value: Float) {
        if (metric == Metric.WEIGHT) {
            setWeightGoal(value, null)
            return
        }
        viewModelScope.launch {
            goalsRepo.setGoal(metric, value)
        }
    }

    fun setWeightGoal(target: Float, start: Float?) {
        viewModelScope.launch {
            if (target <= 0f) {
                goalsRepo.setGoal(Metric.WEIGHT, 0f, weightStartKg = null, updateWeightStart = true)
            } else {
                val unit = settingsRepo.weightUnit.first()
                val storedTargetKg = unit.toKg(target)
                val storedStartKg = start?.takeIf { it > 0f }?.let { unit.toKg(it) }
                goalsRepo.setGoal(
                    Metric.WEIGHT,
                    storedTargetKg,
                    weightStartKg = storedStartKg,
                    updateWeightStart = true,
                )
            }
        }
    }

    /** Deletes a logged record; [onError] receives the failure (e.g. SecurityException if write access was revoked). */
    fun deleteRecord(id: String, onError: (Exception) -> Unit) {
        viewModelScope.launch {
            try {
                manager.deleteRecord(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DetailViewModel", "Failed to delete record", e)
                onError(e)
            }
        }
    }

    companion object {
        fun factory(manager: HealthConnectManager, goalsRepo: GoalsRepository, settingsRepo: SettingsRepository, metric: Metric, dateOffset: Int = 0) = viewModelFactory {
            initializer { DetailViewModel(manager, goalsRepo, settingsRepo, metric, dateOffset) }
        }
    }
}

class SettingsViewModel(
    private val repository: SettingsRepository,
    private val app: Application,
) : ViewModel() {
    // Held as StateFlows for the screen's lifetime: LazyColumn disposes cards scrolled off-screen,
    // and re-collecting a cold DataStore flow would restart each card from its default and then
    // flip to the stored value, replaying every toggle's reveal animation on the way back in.
    // Started eagerly, so the reveals play once when the screen opens and DataStore first answers.
    val dynamicColor = repository.dynamicColor.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val weightUnit = repository.weightUnit.stateIn(viewModelScope, SharingStarted.Eagerly, WeightUnit.defaultForRegion())
    val ketoMode = repository.ketoMode.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val lastLogTimerEnabled = repository.lastLogTimerEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val judgementalMode = repository.judgementalMode.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val bingeCheckMode = repository.bingeCheckMode.stateIn(viewModelScope, SharingStarted.Eagerly, BingeCheckMode.GENTLE)
    val barcodeLookup = repository.barcodeLookup.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setBarcodeLookup(enabled: Boolean) {
        viewModelScope.launch { repository.setBarcodeLookup(enabled) }
    }

    val autoLogCaffeine = repository.autoLogCaffeine.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setAutoLogCaffeine(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoLogCaffeine(enabled) }
    }

    val alwaysBatch = repository.alwaysBatch.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val gramIncrementEnabled = repository.gramIncrementEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val gramIncrement = repository.gramIncrement.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val calorieFastRule = repository.calorieFastRule.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setCalorieFastEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setCalorieFastEnabled(enabled)
            WidgetUpdateWorker.enqueue(app)
        }
    }

    fun setCalorieFastKcal(kcal: Int) {
        viewModelScope.launch {
            repository.setCalorieFastKcal(kcal)
            WidgetUpdateWorker.enqueue(app)
        }
    }

    val fastBreakingCalories = repository.fastBreakingCalories.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val fastingGoalHours = repository.fastingGoalHours.stateIn(viewModelScope, SharingStarted.Eagerly, 16f)
    val fastingNotificationsEnabled = repository.fastingNotificationsEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val caloricBalanceNotificationsEnabled = repository.caloricBalanceNotificationsEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val strictFastingEnabled = repository.strictFastingEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val strictFastingStart = repository.strictFastingStart.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val strictFastingStop = repository.strictFastingStop.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val apiKeyEnabled = repository.apiKeyEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val apiKey = repository.apiKey.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val apiKeyVerificationStatus = repository.apiKeyVerificationStatus.stateIn(viewModelScope, SharingStarted.Eagerly, VerificationStatus.IDLE)
    val geminiModel = repository.geminiModel.stateIn(viewModelScope, SharingStarted.Eagerly, GeminiManager.DEFAULT_MODEL)
    val geminiModelVerificationStatus = repository.geminiModelVerificationStatus.stateIn(viewModelScope, SharingStarted.Eagerly, VerificationStatus.IDLE)
    val syncServerEnabled = repository.syncServerEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val syncServerUrl = repository.syncServerUrl.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val syncServerToken = repository.syncServerToken.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val syncServerVerificationStatus = repository.syncServerVerificationStatus.stateIn(viewModelScope, SharingStarted.Eagerly, VerificationStatus.IDLE)
    val syncServerGoalsEnabled = repository.syncServerGoalsEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val syncServerSettingsEnabled = repository.syncServerSettingsEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // Provider-aware AI settings. The per-provider flows are passed through as cold Flows because
    // the screen re-collects them whenever the chosen provider changes; only the provider itself
    // is held eagerly, since every card depends on it.
    val selfHostedUrl = repository.selfHostedUrl
    fun setSelfHostedUrl(url: String) {
        viewModelScope.launch { repository.setSelfHostedUrl(url) }
    }

    val aiProvider = repository.aiProvider.stateIn(viewModelScope, SharingStarted.Eagerly, AiProviders.PROVIDER_GEMINI)

    fun apiKeyFor(providerId: String): Flow<String> = repository.apiKeyFor(providerId)

    fun modelFor(providerId: String): Flow<String> = repository.modelFor(providerId)

    fun apiKeyVerificationStatusFor(providerId: String): Flow<VerificationStatus> =
        repository.apiKeyVerificationStatusFor(providerId)

    fun modelVerificationStatusFor(providerId: String): Flow<VerificationStatus> =
        repository.modelVerificationStatusFor(providerId)

    fun setAiProvider(providerId: String) {
        viewModelScope.launch { repository.setAiProvider(providerId) }
    }

    fun setApiKeyFor(providerId: String, key: String) {
        viewModelScope.launch { repository.setApiKeyFor(providerId, key) }
    }

    fun setModelFor(providerId: String, model: String) {
        viewModelScope.launch { repository.setModelFor(providerId, model) }
    }

    fun setApiKeyVerificationStatusFor(providerId: String, status: VerificationStatus) {
        viewModelScope.launch { repository.setApiKeyVerificationStatusFor(providerId, status) }
    }

    fun setModelVerificationStatusFor(providerId: String, status: VerificationStatus) {
        viewModelScope.launch { repository.setModelVerificationStatusFor(providerId, status) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { repository.setDynamicColor(enabled) }
    }

    fun setWeightUnit(unit: WeightUnit) {
        viewModelScope.launch { repository.setWeightUnit(unit) }
    }

    fun setKetoMode(enabled: Boolean) {
        viewModelScope.launch { repository.setKetoMode(enabled) }
    }

    fun setLastLogTimerEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setLastLogTimerEnabled(enabled) }
    }

    fun setJudgementalMode(enabled: Boolean) {
        viewModelScope.launch { repository.setJudgementalMode(enabled) }
    }

    fun setBingeCheckMode(mode: BingeCheckMode) {
        viewModelScope.launch { repository.setBingeCheckMode(mode) }
    }

    fun setAlwaysBatch(enabled: Boolean) {
        viewModelScope.launch { repository.setAlwaysBatch(enabled) }
    }

    fun setGramIncrementEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setGramIncrementEnabled(enabled) }
    }

    fun setGramIncrement(increment: Int?) {
        viewModelScope.launch { repository.setGramIncrement(increment) }
    }

    fun setFastBreakingCalories(calories: Int) {
        viewModelScope.launch {
            repository.setFastBreakingCalories(calories)
            // The threshold decides which meal ended the fast, so the fasting widget's fill
            // can move; re-render only after the write lands, as for the goal below.
            WidgetUpdateWorker.enqueue(app)
        }
    }

    fun setFastingGoalHours(hours: Float) {
        viewModelScope.launch {
            repository.setFastingGoalHours(hours)
            // The fasting widget's fill is relative to the goal; re-render it only after the
            // write lands so the worker can't read the old value.
            WidgetUpdateWorker.enqueue(app)
        }
    }

    fun setFastingNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setFastingNotificationsEnabled(enabled) }
    }

    fun setCaloricBalanceNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setCaloricBalanceNotificationsEnabled(enabled)
            if (enabled) {
                WidgetUpdateWorker.enqueue(app)
            } else {
                CaloricBalanceNotificationScheduler.cancel(app)
            }
        }
    }

    fun setStrictFastingEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setStrictFastingEnabled(enabled) }
    }

    fun setStrictFastingStart(time: String) {
        viewModelScope.launch { repository.setStrictFastingStart(time) }
    }

    fun setStrictFastingStop(time: String) {
        viewModelScope.launch { repository.setStrictFastingStop(time) }
    }

    fun setApiKeyEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setApiKeyEnabled(enabled) }
    }

    fun setApiKey(key: String) {
        viewModelScope.launch { repository.setApiKey(key) }
    }

    fun setApiKeyVerificationStatus(status: VerificationStatus) {
        viewModelScope.launch { repository.setApiKeyVerificationStatus(status) }
    }

    fun setGeminiModel(model: String) {
        viewModelScope.launch { repository.setGeminiModel(model) }
    }

    fun setGeminiModelVerificationStatus(status: VerificationStatus) {
        viewModelScope.launch { repository.setGeminiModelVerificationStatus(status) }
    }

    fun setSyncServerEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setSyncServerEnabled(enabled) }
    }

    fun setSyncServerUrl(url: String) {
        viewModelScope.launch { repository.setSyncServerUrl(url) }
    }

    fun setSyncServerToken(token: String) {
        viewModelScope.launch { repository.setSyncServerToken(token) }
    }

    fun setSyncServerVerificationStatus(status: VerificationStatus) {
        viewModelScope.launch { repository.setSyncServerVerificationStatus(status) }
    }

    fun setSyncServerGoalsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setSyncServerGoalsEnabled(enabled) }
    }

    fun setSyncServerSettingsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setSyncServerSettingsEnabled(enabled) }
    }

    companion object {
        fun factory(repository: SettingsRepository) = viewModelFactory {
            initializer {
                SettingsViewModel(repository, checkNotNull(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]))
            }
        }
    }
}
