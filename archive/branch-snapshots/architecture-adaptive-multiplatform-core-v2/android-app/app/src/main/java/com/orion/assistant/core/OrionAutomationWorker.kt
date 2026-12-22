package com.orion.assistant.core

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Executes only bounded, local, read-only status checks. No model is loaded by a background job. */
class OrionAutomationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_RULE_ID) ?: return Result.failure()
        val store = OrionAutomationStore(applicationContext)
        val rule = store.get(id) ?: return Result.success()
        if (!rule.enabled || rule.skillId !in OrionAutomationStore.SCHEDULABLE_SKILLS) return Result.success()

        val now = System.currentTimeMillis().coerceAtLeast(1L)
        val skillSettings = OrionSkillSettingsStore(applicationContext)
        val skill = skillSettings.buildRegistry().get(rule.skillId)
        val policyRule = OrionAutomationRule(
            id = rule.id,
            skillId = rule.skillId,
            enabled = rule.enabled,
            intervalMinutes = rule.intervalMinutes,
            createdAtEpochMillis = rule.createdAtEpochMillis,
            lastRunEpochMillis = rule.lastRunEpochMillis
        )
        if (!OrionAutomationPolicy.isDue(policyRule, skill, now)) return Result.success()
        // Recheck the explicit per-skill grant immediately before the background read.
        if (!skillSettings.isGranted(rule.skillId)) {
            store.recordRun(id, now, "blocked", "Autorisation de compétence retirée.")
            return Result.success()
        }

        val outcome = runCatching {
            when (rule.skillId) {
                "device.status" -> {
                    val profile = AndroidCapabilityProfiler.collect(applicationContext, forceRefresh = true)
                    "Appareil : ${profile.deviceName}; ${profile.osVersion}; RAM disponible : ${profile.availableRamBytes / (1024 * 1024)} Mio; batterie : ${profile.batteryPercent?.let { "$it %" } ?: "indisponible"}; réseau : ${profile.networkTransport}; thermique : ${profile.thermalStatus}."
                }
                "model.status" -> {
                    val loaded = OrionCore.get(applicationContext).isModelLoaded()
                    if (loaded) "Moteur GGUF chargé." else "Aucun modèle GGUF n'est actuellement chargé."
                }
                else -> return Result.failure()
            }
        }
        val status = if (outcome.isSuccess) "completed" else "failed"
        val message = outcome.getOrElse { "Vérification indisponible : ${it.javaClass.simpleName}." }
        if (!store.recordRun(id, now, status, message)) return Result.success()
        return Result.success()
    }

    companion object { const val KEY_RULE_ID = "orion.automation.rule_id" }
}
