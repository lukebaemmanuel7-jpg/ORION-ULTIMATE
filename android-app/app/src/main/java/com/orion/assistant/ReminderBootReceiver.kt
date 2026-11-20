package com.orion.assistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.orion.assistant.core.ReminderScheduler

/** Restaure les rappels locaux après un redémarrage ou une mise à jour de l'application. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> ReminderScheduler(context.applicationContext).restorePending()
        }
    }
}
