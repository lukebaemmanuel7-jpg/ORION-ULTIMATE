package com.orion.assistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class OrionAutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getStringExtra(OrionAutomationScheduler.EXTRA_RULE_ID) ?: return
        OrionAutomationScheduler(context).onAlarm(id)
    }
}
