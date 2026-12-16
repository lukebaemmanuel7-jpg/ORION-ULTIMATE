package com.orion.assistant.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import android.Manifest

/**
 * Foreground-service lifecycle for the future local KWS engine.
 *
 * Deliberately fails closed while no acoustically validated engine is installed:
 * it never opens the microphone, records audio, or pretends that wake-word detection
 * is active. Start is accepted only from an explicit in-app action while RECORD_AUDIO
 * is already granted.
 */
class OrionWakeWordService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_START -> startOnlyIfEngineReady(startId)
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startOnlyIfEngineReady(startId: Int) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf(startId)
            return
        }
        val notification = createForegroundNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        // A validated engine adapter must be registered before microphone capture is enabled.
        // No adapter is shipped yet; do not open AudioRecord or leave a misleading active service.
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    companion object {
        const val ACTION_START = "com.orion.assistant.voice.action.START_WAKE_WORD"
        const val ACTION_STOP = "com.orion.assistant.voice.action.STOP_WAKE_WORD"
        private const val CHANNEL_ID = "orion_wake_word"
        private const val NOTIFICATION_ID = 8104

        internal fun createForegroundNotification(service: Service): Notification {
            val manager = service.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "ORION — activation vocale",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply { description = "État du service d'activation vocale ORION" }
                )
            }
            return NotificationCompat.Builder(service, CHANNEL_ID)
                .setSmallIcon(com.orion.assistant.R.drawable.ic_orion_launcher)
                .setContentTitle("ORION — activation vocale")
                .setContentText("Service indisponible : modèle acoustique non validé.")
                .setOngoing(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build()
        }
    }
}
