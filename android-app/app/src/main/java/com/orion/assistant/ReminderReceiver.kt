package com.orion.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.orion.assistant.core.ReminderScheduler

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Rappels ORION", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Rappel ORION"
        val id = intent.getIntExtra(EXTRA_ID, 1)
        // Un rappel ponctuel est retiré du stockage avant l'affichage pour ne pas
        // être rejoué à chaque redémarrage. La permission peut être refusée.
        ReminderScheduler.removePersisted(context, id)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("ORION — Rappel")
            .setContentText(title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(title))
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { manager.notify(id, notification) }
    }
    companion object {
        const val CHANNEL = "orion_reminders"
        const val EXTRA_TITLE = "orion.reminder.title"
        const val EXTRA_ID = "orion.reminder.id"
    }
}
