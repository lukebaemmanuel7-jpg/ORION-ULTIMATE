package com.orion.assistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.OneTimeWorkRequest
import androidx.work.Data
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.orion.assistant.core.OrionWatchtowerCheckCoordinator
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * WorkManager scheduling is intentionally periodic rather than exact-time:
 * Android may defer work for battery and system health.
 */
object OrionWatchtowerWorkScheduler {
    const val UNIQUE_WORK_NAME = "orion.watchtower.periodic.v1"
    const val PERIOD_MINUTES = 15L

    fun ensureScheduled(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequest.Builder(
            OrionWatchtowerWorker::class.java,
            PERIOD_MINUTES,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun enqueueImmediate(context: Context) {
        val request = OneTimeWorkRequest.Builder(OrionWatchtowerWorker::class.java)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                Data.Builder()
                    .putBoolean(OrionWatchtowerWorker.INPUT_FORCE_CHECK, true)
                    .build()
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "orion.watchtower.manual.v1",
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}

class OrionWatchtowerWorker(
    context: Context,
    parameters: WorkerParameters
) : Worker(context, parameters) {
    override fun doWork(): Result {
        val app = applicationContext as? OrionApplication ?: return Result.retry()
        return try {
            app.heavyTaskCoordinator.execute("watchtower.check") { runWatchtowerWork() }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun runWatchtowerWork(): Result {
        return try {
            val preferences = AndroidEncryptedOrionPreferences(
                File(applicationContext.filesDir, "data/preferences/settings.enc")
            )
            val store = AndroidEncryptedOrionWatchStore(preferences)
            val engine = com.orion.assistant.core.OrionWatchtowerEngine(store)
            if (engine.listWatches().isEmpty()) return Result.success()
            val forceCheck = inputData.getBoolean(INPUT_FORCE_CHECK, false)
            if (!forceCheck && !preferences.getBoolean("watchtower_auto_enabled", false)) {
                return Result.success()
            }
            // Notification permission controls only alert delivery, never the
            // monitoring itself. Keep snapshots current even when notifications
            // are disabled; postChangeNotification() checks the OS grant again.
            val batch = OrionWatchtowerCheckCoordinator(engine, maxChecksPerRun = 20)
                .checkDue(
                    provider = OrionHttpsWatchtowerSnapshotProvider(),
                    force = forceCheck
                )

            batch.changed.forEach { changed ->
                val entry = engine.listWatches().firstOrNull { it.id == changed.watchId }
                    ?: return@forEach
                postChangeNotification(entry.topic, changed.title, changed.preview, entry.id)
            }

            if (batch.failures.isNotEmpty()) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun notificationsAvailable(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = manager.getNotificationChannel(CHANNEL_ID)
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return true
    }

    private fun postChangeNotification(topic: String, title: String, preview: String, watchId: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 33 &&
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Alertes Watchtower",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Signale les changements détectés sur les sources surveillées par ORION."
                }
            )
        }

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("orion_open_section", "watchtower")
            putExtra("orion_watch_id", watchId)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            watchId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = preview.replace(Regex("\\s+"), " ").take(150)
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(applicationContext, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(applicationContext)
        }
            .setSmallIcon(R.drawable.ic_orion_notification)
            .setContentTitle("ORION — changement détecté : ${topic.take(80)}")
            .setContentText(if (title.isNotBlank()) "${title.take(70)} — $text" else text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        manager.notify(watchId.hashCode() and 0x7fffffff, notification)
    }

    companion object {
        const val INPUT_FORCE_CHECK = "force_check"
        private const val CHANNEL_ID = "orion_watchtower_changes"
    }
}
