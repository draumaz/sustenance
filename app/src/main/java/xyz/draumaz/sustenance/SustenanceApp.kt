package xyz.draumaz.sustenance

import android.app.Application
import kotlinx.coroutines.flow.combine
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.CalorieFasting
import xyz.draumaz.sustenance.data.GoalsRepository
import xyz.draumaz.sustenance.data.HealthConnectManager
import xyz.draumaz.sustenance.data.SettingsRepository
import xyz.draumaz.sustenance.notifications.NotificationHelper
import xyz.draumaz.sustenance.sync.ServerSyncManager
import xyz.draumaz.sustenance.sync.ServerSyncWorker
import xyz.draumaz.sustenance.widget.WidgetUpdateScheduler

class SustenanceApp : Application() {
    val healthConnect: HealthConnectManager by lazy { HealthConnectManager(this) }
    val goals: GoalsRepository by lazy { GoalsRepository(this) }
    val settings: SettingsRepository by lazy { SettingsRepository(this) }
    val calorieFasting by lazy {
        val rules = combine(settings.calorieFastRule, goals.goals) { rule, targets ->
            rule.copy(balanceGoal = targets[Metric.CALORIC_BALANCE] ?: 0f)
        }
        CalorieFasting(
            rules, healthConnect.changes, healthConnect::readMealEnergy,
            readBurn = healthConnect::readFastingBurn,
        )
    }
    val serverSync: ServerSyncManager by lazy { ServerSyncManager(this, healthConnect, goals, settings) }

    override fun onCreate() {
        super.onCreate()
        healthConnect.onLocalNutritionDeleted = { serverSync.onLocalNutritionDeleting(it) }
        healthConnect.onLocalNutritionWritten = { ServerSyncWorker.enqueueNow(this) }
        goals.onLocalGoalsChanged = { ServerSyncWorker.enqueueNow(this) }
        settings.onLocalSettingsChanged = { ServerSyncWorker.enqueueNow(this) }
        WidgetUpdateScheduler.ensureScheduled(this)
        ServerSyncWorker.ensurePeriodicScheduled(this)
        NotificationHelper.createNotificationChannels(this)
    }
}
