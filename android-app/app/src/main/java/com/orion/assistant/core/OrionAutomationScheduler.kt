package com.orion.assistant.core

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/** Schedules only persistent, read-only status routines; WorkManager enforces Android's 15-minute floor. */
class OrionAutomationScheduler(context: Context) {
    private val app = context.applicationContext
    private val store = OrionAutomationStore(app)
    private val work = WorkManager.getInstance(app)

    fun all(): List<OrionStoredAutomation> = store.all()

    fun create(skillId: String, intervalMinutes: Long): OrionStoredAutomation {
        require(OrionSkillSettingsStore(app).isGranted(skillId)) {
            "Accorde d'abord l'autorisation de cette compétence dans l'écran COMPÉTENCES."
        }
        val rule = store.create(skillId, intervalMinutes)
        try {
            enqueue(rule)
            return rule
        } catch (error: Exception) {
            store.delete(rule.id)
            throw error
        }
    }

    fun setEnabled(id: String, enabled: Boolean): Boolean {
        val rule = store.get(id) ?: return false
        if (enabled && !OrionSkillSettingsStore(app).isGranted(rule.skillId)) return false
        if (!store.setEnabled(id, enabled)) return false
        if (enabled) store.get(id)?.let(::enqueue) else cancelWork(id)
        return true
    }

    fun delete(id: String): Boolean {
        cancelWork(id)
        return store.delete(id)
    }

    private fun enqueue(rule: OrionStoredAutomation) {
        if (!rule.enabled || rule.skillId !in OrionAutomationStore.SCHEDULABLE_SKILLS) return
        val request = PeriodicWorkRequestBuilder<OrionAutomationWorker>(
            rule.intervalMinutes.coerceIn(15L, 365L * 24L * 60L), TimeUnit.MINUTES
        )
            .setInitialDelay(rule.intervalMinutes, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                    .build()
            )
            .setInputData(workDataOf(OrionAutomationWorker.KEY_RULE_ID to rule.id))
            .build()
        work.enqueueUniquePeriodicWork(
            WORK_PREFIX + rule.id,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    private fun cancelWork(id: String) {
        work.cancelUniqueWork(WORK_PREFIX + id)
    }

    companion object { private const val WORK_PREFIX = "orion_readonly_automation_" }
}
