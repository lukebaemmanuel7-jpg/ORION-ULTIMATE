package com.orion.assistant

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Alarmes locaux et relance vocale si la notification n'est pas acquittée. */
class OrionReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_TASK_ID).orEmpty()
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> OrionAgendaTasks.rescheduleAll(context)
            ACTION_ACK -> if (id.isNotBlank()) OrionAgendaTasks.acknowledge(context, id)
            ACTION_SNOOZE -> {
                val task = OrionAgendaTasks.find(context, id)
                if (task != null) OrionAgendaTasks.schedule(context, task.copy(dueAt = System.currentTimeMillis() + 5 * 60_000L))
            }
            ACTION_REMIND -> if (id.isNotBlank()) {
                val task = OrionAgendaTasks.find(context, id) ?: return
                if (!task.done) {
                    showReminder(context, task.id, task.title, false)
                    scheduleEscalation(context, task.id, task.title)
                }
            }
            ACTION_ESCALATE -> if (id.isNotBlank()) {
                val task = OrionAgendaTasks.find(context, id) ?: return
                if (!task.done) {
                    showReminder(context, task.id, task.title, true)
                    speak(context, "Rappel ORION. Tu n'as pas encore confirmé la tâche : ${task.title}.")
                }
            }
        }
    }

    private fun showReminder(context: Context, id: String, title: String, escalation: Boolean) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Alarmes et rappels ORION", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rappels de tâches avec son et vibration"
                enableVibration(true)
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), null)
            }
            manager.createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            context, id.hashCode(), Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val ackIntent = Intent(context, OrionReminderReceiver::class.java).apply {
            action = ACTION_ACK; putExtra(EXTRA_TASK_ID, id)
            data = Uri.parse("orion://ack/${Uri.encode(id)}")
        }
        val snoozeIntent = Intent(context, OrionReminderReceiver::class.java).apply {
            action = ACTION_SNOOZE; putExtra(EXTRA_TASK_ID, id)
            data = Uri.parse("orion://snooze/${Uri.encode(id)}")
        }
        val ack = PendingIntent.getBroadcast(context, id.hashCode() + 11, ackIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val snooze = PendingIntent.getBroadcast(context, id.hashCode() + 12, snoozeIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (escalation) "ORION • RAPPEL VOCAL" else "ORION • ALARME DE TÂCHE")
            .setContentText(title)
            .setStyle(Notification.BigTextStyle().bigText(if (escalation) "Tu n'as pas encore confirmé : $title" else "C'est le moment prévu pour : $title"))
            .setContentIntent(open)
            .setAutoCancel(false)
            .setOngoing(!escalation)
            .addAction(Notification.Action.Builder(null, "J'AI VU", ack).build())
            .addAction(Notification.Action.Builder(null, "RAPPEL +5 MIN", snooze).build())
            .setCategory(Notification.CATEGORY_ALARM)
            .setPriority(Notification.PRIORITY_MAX)
            .build()
        manager.notify(id.hashCode(), notification)
    }

    private fun scheduleEscalation(context: Context, id: String, title: String) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, OrionReminderReceiver::class.java).apply {
            action = ACTION_ESCALATE
            data = Uri.parse("orion://task/${Uri.encode(id)}?stage=1")
            putExtra(EXTRA_TASK_ID, id)
        }
        val pending = PendingIntent.getBroadcast(context, id.hashCode() + 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val at = System.currentTimeMillis() + 5 * 60_000L
        if (Build.VERSION.SDK_INT >= 31 && alarm.canScheduleExactAlarms()) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    private fun speak(context: Context, message: String) {
        val tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsHolder?.let { engine ->
                    engine.language = Locale.FRENCH
                    engine.speak(message, TextToSpeech.QUEUE_FLUSH, null, "orion-reminder-voice")
                }
            }
        }
        ttsHolder = tts
        // L'alerte vocale est best-effort : Android peut limiter le TTS lancé depuis l'arrière-plan.
        tts.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { tts.shutdown(); ttsHolder = null }
            @Deprecated("Deprecated by Android")
            override fun onError(utteranceId: String?) { tts.shutdown(); ttsHolder = null }
        })
    }

    companion object {
        const val ACTION_REMIND = "com.orion.assistant.REMIND"
        const val ACTION_ESCALATE = "com.orion.assistant.ESCALATE"
        const val ACTION_ACK = "com.orion.assistant.ACK"
        const val ACTION_SNOOZE = "com.orion.assistant.SNOOZE"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_STAGE = "stage"
        private const val CHANNEL = "orion_task_alarms"
        @Volatile private var ttsHolder: TextToSpeech? = null
    }
}
