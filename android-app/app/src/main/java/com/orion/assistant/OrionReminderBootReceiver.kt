package com.orion.assistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restores only user-scheduled one-shot alarms after reboot or app replacement. */
class OrionReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED || intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            OrionReminderScheduler(context.applicationContext).restorePending()
            OrionAutomationScheduler(context.applicationContext).restorePending()
        }
    }
}