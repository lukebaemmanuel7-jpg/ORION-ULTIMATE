package com.orion.assistant.ui.design

import com.orion.assistant.AndroidEncryptedOrionMemoryRepository
import com.orion.assistant.core.OrionTaskStats

/**
 * Central read-only snapshot of real ORION statistics.
 *
 * Values remain null when the backing service or measurement is unavailable.
 * No secondary storage, synthetic counters, or inferred values are introduced.
 */
object OrionStatsProvider {

    data class Snapshot(
        val tasksTotal: Int?,
        val tasksCompleted: Int?,
        val tasksPending: Int?,
        val tasksInProgress: Int?,
        val tasksOverdue: Int?,
        val memoryCount: Int?,
        val knowledgeCount: Int?,
        val conversationCount: Int?,
        val trustedPeers: Int?,
        val activePeers: Int?,
        val ramUsedPercent: Int?,
        val batteryPercent: Int?,
        val signingHardwareBacked: Boolean?
    )

    fun snapshot(): Snapshot {
        val services = OrionServiceLocator.snapshot()
            ?: return Snapshot(null, null, null, null, null, null, null, null,
                null, null, null, null, null)

        val taskStats: OrionTaskStats? = runCatching {
            services.taskManager.stats()
        }.getOrNull()

        // The CORE interface exposes search(), not a count/snapshot API.
        // Count only when the concrete encrypted Android repository exposes snapshot().
        val memoryCount = runCatching {
            (services.memoryRepository as? AndroidEncryptedOrionMemoryRepository)
                ?.snapshot()?.size
        }.getOrNull()

        val knowledgeCount = runCatching {
            services.dataRepository.listKnowledge(limit = 5000).size
        }.getOrNull()

        val conversationCount = runCatching {
            services.dataRepository.listConversationIds().size
        }.getOrNull()

        val peers = runCatching {
            services.identityService.peerTrustStore().listTrustedPeers()
        }.getOrNull()

        val nowSeconds = System.currentTimeMillis() / 1000L
        val activePeers = peers?.count { it.expiresAtEpochSeconds > nowSeconds }

        val runtime = runCatching { services.runtimeProbe.snapshot() }.getOrNull()
        val ramUsedPercent = runtime?.let {
            if (it.totalRamBytes > 0L) {
                (((it.totalRamBytes - it.availableRamBytes).coerceAtLeast(0L) * 100L) /
                    it.totalRamBytes).toInt().coerceIn(0, 100)
            } else null
        }

        val hardwareBacked = runCatching {
            services.identityService.existingIdentity()?.let {
                services.identityService.signingKeyHardwareBacked(it)
            }
        }.getOrNull()

        return Snapshot(
            tasksTotal = taskStats?.total,
            tasksCompleted = taskStats?.completed,
            tasksPending = taskStats?.pending,
            tasksInProgress = taskStats?.inProgress,
            tasksOverdue = taskStats?.overdue,
            memoryCount = memoryCount,
            knowledgeCount = knowledgeCount,
            conversationCount = conversationCount,
            trustedPeers = peers?.size,
            activePeers = activePeers,
            ramUsedPercent = ramUsedPercent,
            batteryPercent = runtime?.batteryPercent,
            signingHardwareBacked = hardwareBacked
        )
    }

    fun format(value: Number?): String = value?.toString() ?: "—"
}
