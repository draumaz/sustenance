package xyz.draumaz.sustenance.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import xyz.draumaz.sustenance.R

object NotificationHelper {
    fun createNotificationChannels(context: Context) {
        val importance = NotificationManager.IMPORTANCE_DEFAULT
        val fastingChannel = NotificationChannel(
            FastingNotificationWorker.CHANNEL_ID,
            context.getString(R.string.notification_channel_fasting),
            importance,
        ).apply {
            description = context.getString(R.string.fasting_notifications_summary)
        }
        val caloricBalanceChannel = NotificationChannel(
            CaloricBalanceNotificationWorker.CHANNEL_ID,
            context.getString(R.string.notification_channel_caloric_balance),
            importance,
        ).apply {
            description = context.getString(R.string.caloric_balance_notifications_summary)
        }
        val notificationManager: NotificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannels(listOf(fastingChannel, caloricBalanceChannel))
    }
}
