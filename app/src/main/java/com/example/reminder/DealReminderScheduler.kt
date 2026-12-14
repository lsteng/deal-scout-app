package com.example.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.DealEntity

object DealReminderScheduler {

    const val CHANNEL_ID = "deal_expiry_reminders"
    const val EXTRA_DEAL_ID = "extra_deal_id"
    const val EXTRA_DEAL_TITLE = "extra_deal_title"
    const val EXTRA_DEAL_PRICE = "extra_deal_price"
    const val EXTRA_DEAL_STORE = "extra_deal_store"
    const val EXTRA_DEAL_DATE = "extra_deal_date"

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.reminder_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.reminder_channel_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun scheduleReminder(context: Context, deal: DealEntity, triggerAtMillis: Long) {
        ensureNotificationChannel(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildReminderPendingIntent(context, deal)
        val safeTrigger = maxOf(triggerAtMillis, System.currentTimeMillis() + 5_000L)
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
    }

    fun cancelReminder(context: Context, dealId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, DealReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            dealId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    fun showDealNotification(
        context: Context,
        dealId: String,
        title: String,
        priceSummary: String,
        storeName: String,
        dateRangeText: String,
    ): Boolean {
        ensureNotificationChannel(context)
        if (!hasNotificationPermission(context)) return false

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_DEAL_ID, dealId)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            dealId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val bodyText = buildString {
            if (priceSummary.isNotBlank()) append(priceSummary)
            if (storeName.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(storeName)
            }
            if (dateRangeText.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(dateRangeText)
            }
        }.ifBlank { "點擊查看收藏的優惠商品詳情" }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("優惠提醒：$title")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(dealId.hashCode(), notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun buildReminderPendingIntent(context: Context, deal: DealEntity): PendingIntent {
        val intent = Intent(context, DealReminderReceiver::class.java).apply {
            putExtra(EXTRA_DEAL_ID, deal.id)
            putExtra(EXTRA_DEAL_TITLE, deal.title)
            putExtra(EXTRA_DEAL_PRICE, deal.displayPriceSummary())
            putExtra(EXTRA_DEAL_STORE, deal.storeName)
            putExtra(EXTRA_DEAL_DATE, deal.dateRangeText)
        }
        return PendingIntent.getBroadcast(
            context,
            deal.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
