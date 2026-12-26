package xyz.draumaz.sustenance.notifications

import android.content.Context
import android.util.Log
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import xyz.draumaz.sustenance.SustenanceApp
import xyz.draumaz.sustenance.data.HealthConnectManager
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.util.runCatchingCancellable
import java.time.LocalDate

object CaloricBalanceNotificationScheduler {
    private const val WORK_NAME = "caloric_balance_goal_notification"

    internal enum class Decision {
        NOTIFY,
        CANCEL,
        KEEP,
    }

    /**
     * Pure rule shared by foreground and background callers. A notification fires at most once per
     * local calendar day ([lastNotifiedDate] == [todayDate]). Unknown (null) readings return
     * [Decision.KEEP] so a failed read never cancels queued work.
     */
    internal fun decide(
        enabled: Boolean,
        todayBalance: Float?,
        todayFood: Float?,
        balanceGoal: Float,
        lastNotifiedDate: String,
        todayDate: String,
    ): Decision {
        if (!enabled || balanceGoal == 0f || lastNotifiedDate == todayDate) {
            return Decision.CANCEL
        }
        if (todayBalance == null || todayFood == null) {
            return Decision.KEEP
        }
        return if (isGoalMet(todayBalance, todayFood, balanceGoal)) {
            Decision.NOTIFY
        } else {
            Decision.CANCEL
        }
    }

    /**
     * True when [todayBalance] (`burned - eaten`) meets [balanceGoal]: positive goals are daily
     * deficits, negative goals are daily surpluses. Requires food logged today ([todayFood] > 0)
     * so resting BMR alone doesn't trigger a deficit notification before breakfast.
     */
    internal fun isGoalMet(todayBalance: Float, todayFood: Float, balanceGoal: Float): Boolean {
        if (balanceGoal == 0f || todayFood <= 0f) return false
        return if (balanceGoal > 0f) {
            todayBalance >= balanceGoal
        } else {
            todayBalance <= balanceGoal
        }
    }

    /**
     * One shared decision for "should today's caloric balance notification fire": used live by
     * the dashboard and by background re-syncs so both paths can't drift.
     */
    fun apply(
        context: Context,
        enabled: Boolean,
        todayBalance: Float?,
        todayFood: Float?,
        balanceGoal: Float,
        lastNotifiedDate: String,
        today: LocalDate = LocalDate.now(),
    ) {
        val todayDate = today.toString()
        when (decide(enabled, todayBalance, todayFood, balanceGoal, lastNotifiedDate, todayDate)) {
            Decision.NOTIFY -> enqueue(context, balanceGoal, todayDate)
            Decision.CANCEL -> cancel(context)
            Decision.KEEP -> Unit
        }
    }

    /**
     * Re-derives the notification decision from live Health Connect data for background workers,
     * keeping the notification honest when food or calories burned update while the app is closed.
     * Leaves pending work untouched when permissions are missing or reads fail.
     */
    suspend fun syncWithHealthConnect(context: Context) {
        val app = context.applicationContext as SustenanceApp
        if (!app.settings.caloricBalanceNotificationsEnabled.first()) {
            cancel(context)
            return
        }

        val balanceGoal = app.goals.goals.first()[Metric.CALORIC_BALANCE] ?: 0f
        if (balanceGoal == 0f) {
            cancel(context)
            return
        }

        val today = LocalDate.now()
        val lastNotifiedDate = app.settings.lastCaloricBalanceNotificationDate.first()
        if (lastNotifiedDate == today.toString()) {
            cancel(context)
            return
        }

        val granted = runCatchingCancellable { app.healthConnect.grantedPermissions() }.getOrDefault(emptySet())
        val requiredPermissions = listOf(
            HealthConnectManager.PERMISSION_READ_IN_BACKGROUND,
            HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(NutritionRecord::class),
        )
        if (!requiredPermissions.all { it in granted }) return

        // Null means the read failed, so leave existing work untouched (same as apply()).
        val burnSeries = runCatchingCancellable {
            app.healthConnect.readDailySeries(Metric.TOTAL_CALORIES, days = 1, dateOffset = 0)
        }.getOrNull() ?: return
        val foodSeries = runCatchingCancellable {
            app.healthConnect.readDailySeries(Metric.FOOD, days = 1, dateOffset = 0)
        }.getOrNull() ?: return

        val todayBurn = burnSeries.lastOrNull()?.value ?: 0f
        val todayFood = foodSeries.lastOrNull()?.value ?: 0f

        apply(
            context = context,
            enabled = true,
            todayBalance = todayBurn - todayFood,
            todayFood = todayFood,
            balanceGoal = balanceGoal,
            lastNotifiedDate = lastNotifiedDate,
            today = today,
        )
    }

    private fun enqueue(context: Context, balanceGoal: Float, targetDate: String) {
        Log.d("CaloricBalanceScheduler", "Goal met ($balanceGoal) for $targetDate, enqueuing notification")
        val data = Data.Builder()
            .putFloat(CaloricBalanceNotificationWorker.EXTRA_BALANCE_GOAL, balanceGoal)
            .putString(CaloricBalanceNotificationWorker.EXTRA_TARGET_DATE, targetDate)
            .build()
        val request = OneTimeWorkRequestBuilder<CaloricBalanceNotificationWorker>()
            .setInputData(data)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}
