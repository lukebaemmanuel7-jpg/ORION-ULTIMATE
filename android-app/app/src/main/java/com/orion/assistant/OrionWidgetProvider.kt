package com.orion.assistant

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Widget d'accueil ORION.
 *
 * Affiche l'heure locale et un état prudent tant que le CORE
 * n'a pas fourni un état de santé vérifié.
 */
class OrionWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_CLOCK_TICK = "com.orion.assistant.WIDGET_CLOCK_TICK"
        private const val CLOCK_REQUEST_CODE = 7101
        private const val CLOCK_INTERVAL_MS = 60_000L

        /** Actualise tous les widgets ORION, notamment après un changement d'état du CORE. */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, OrionWidgetProvider::class.java)
            )
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, buildViews(context))
        }

        private fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.orion_widget)
            val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            views.setTextViewText(R.id.widget_time, time)

            // Ne jamais afficher ONLINE sans confirmation explicite du CORE.
            views.setTextViewText(
                R.id.widget_status,
                context.getString(R.string.orion_widget_status_unknown)
            )

            val openApp = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                0,
                openApp,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_orb, pending)
            views.setOnClickPendingIntent(R.id.widget_title, pending)
            views.setOnClickPendingIntent(R.id.widget_time, pending)
            views.setOnClickPendingIntent(R.id.widget_status, pending)
            return views
        }

        private fun clockPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, OrionWidgetProvider::class.java).apply {
                action = ACTION_CLOCK_TICK
            }
            return PendingIntent.getBroadcast(
                context,
                CLOCK_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun scheduleUpdates(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                ?: return
            alarmManager.setInexactRepeating(
                AlarmManager.RTC,
                System.currentTimeMillis() + CLOCK_INTERVAL_MS,
                CLOCK_INTERVAL_MS,
                clockPendingIntent(context)
            )
        }

        private fun cancelUpdates(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                ?: return
            val pending = clockPendingIntent(context)
            alarmManager.cancel(pending)
            pending.cancel()
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val views = buildViews(context)
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, views) }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        scheduleUpdates(context)
    }

    override fun onDisabled(context: Context) {
        cancelUpdates(context)
        super.onDisabled(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_CLOCK_TICK) updateAll(context)
    }
}
