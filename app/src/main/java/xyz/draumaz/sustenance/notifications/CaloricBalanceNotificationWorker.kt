package xyz.draumaz.sustenance.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import xyz.draumaz.sustenance.MainActivity
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.SustenanceApp
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.formatValue
import java.time.LocalDate
import kotlin.math.abs

class CaloricBalanceNotificationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        Log.d("CaloricBalanceWorker", "doWork started")
        val app = applicationContext as SustenanceApp
        val balanceGoal = inputData.getFloat(EXTRA_BALANCE_GOAL, 0f)
        val targetDate = inputData.getString(EXTRA_TARGET_DATE)?.takeIf { it.isNotBlank() }
            ?: LocalDate.now().toString()

        if (balanceGoal == 0f) return Result.success()
        if (!app.settings.caloricBalanceNotificationsEnabled.first()) return Result.success()
        if (app.settings.lastCaloricBalanceNotificationDate.first() == targetDate) return Result.success()

        // Record before notifying so concurrent foreground/background triggers can't double-fire.
        app.settings.setLastCaloricBalanceNotificationDate(targetDate)
        showNotification(balanceGoal)
        return Result.success()
    }

    private fun showNotification(balanceGoal: Float) {
        Log.d("CaloricBalanceWorker", "Showing notification for balance goal: $balanceGoal")
        val notificationManager =
            applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val goalText = Metric.CALORIC_BALANCE.formatValue(abs(balanceGoal))
        val bodyRes = if (balanceGoal > 0f) {
            R.string.caloric_balance_deficit_met_body
        } else {
            R.string.caloric_balance_surplus_met_body
        }
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(applicationContext.getString(R.string.caloric_balance_goal_met_title))
            .setContentText(applicationContext.getString(bodyRes, goalText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openCaloricBalanceIntent())
            .setAutoCancel(true)

        notificationManager.notify(NOTIFICATION_ID, builder.build())
    }

    private fun openCaloricBalanceIntent(): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_METRIC, Metric.CALORIC_BALANCE.key)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            applicationContext,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_ID = "caloric_balance_notifications"
        const val NOTIFICATION_ID = 1002
        const val EXTRA_BALANCE_GOAL = "extra_balance_goal"
        const val EXTRA_TARGET_DATE = "extra_target_date"
    }
}
