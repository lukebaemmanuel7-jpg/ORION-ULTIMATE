package com.orion.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

class OrionReminderReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent?) {
        val title = intent?.getStringExtra(OrionReminderScheduler.EXTRA_TITLE)?.take(180) ?: "Rappel ORION"
        val id = intent?.getIntExtra(OrionReminderScheduler.EXTRA_ID, 0) ?: 0
        if (id > 0) OrionReminderScheduler.removePersisted(context, id)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Rappels ORION", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL)
            else Notification.Builder(context)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("ORION — Rappel").setContentText(title).setAutoCancel(true).build()
        manager.notify(id.takeIf { it > 0 } ?: title.hashCode(), notification)
    }
    companion object { private const val CHANNEL = "orion_reminders" }
}