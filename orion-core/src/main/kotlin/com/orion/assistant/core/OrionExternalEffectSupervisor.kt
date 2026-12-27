package com.orion.assistant.core

/** Read-only operational classification for the durable external-effect journal. */
enum class OrionExternalEffectAttention {
    NONE,
    WAITING,
    RETRY_REQUIRES_AUTHORIZATION,
    RECONCILIATION_REQUIRED,
    DISPATCH_STALE_REVIEW_REQUIRED,
    STORAGE_REVIEW_REQUIRED
}

data class OrionExternalEffectStateCount(
    val state: OrionExternalEffectState,
    val count: Int
)

data class OrionExternalEffectSupervisionItem(
    val effectId: String,
    val taskId: String,
    val providerId: String,
    val operationId: String,
    val state: OrionExternalEffectState,
    val attention: OrionExternalEffectAttention,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val ageMillis: Long,
    val attemptCount: Int,
    val lastErrorCode: String?
)

data class OrionExternalEffectSupervisionSnapshot(
    val generatedAtEpochMillis: Long,
    val totalEntries: Int,
    val stateCounts: List<OrionExternalEffectStateCount>,
    val attentionCounts: Map<OrionExternalEffectAttention, Int>,
    val items: List<OrionExternalEffectSupervisionItem>,
    val omittedItems: Int,
    val storageAvailable: Boolean
)

/**
 * CORE read-only supervision. This class never changes journal state, retries
 * effects, invokes providers, or resolves human-review cases.
 *
 * DISPATCHING entries older than the configured threshold are flagged for
 * review, not silently converted: only recovery code with reliable evidence
 * may classify them as unknown or not-applied.
 */
class OrionExternalEffectSupervisor(
    private val journal: OrionExternalEffectJournal,
    private val clock: () -> Long = System::currentTimeMillis,
    private val staleDispatchAfterMillis: Long = DEFAULT_STALE_DISPATCH_MILLIS,
    private val maxSnapshotItems: Int = DEFAULT_MAX_SNAPSHOT_ITEMS
) {
    init {
        require(staleDispatchAfterMillis > 0)
        require(maxSnapshotItems in 1..MAX_SNAPSHOT_ITEMS)
    }

    fun snapshot(limit: Int = maxSnapshotItems): OrionExternalEffectSupervisionSnapshot {
        require(limit in 1..maxSnapshotItems)
        val now = runCatching { clock() }.getOrDefault(0L).coerceAtLeast(0L)
        val entries = try {
            journal.snapshot()
        } catch (_: Exception) {
            return OrionExternalEffectSupervisionSnapshot(
                generatedAtEpochMillis = now,
                totalEntries = 0,
                stateCounts = OrionExternalEffectState.values().map {
                    OrionExternalEffectStateCount(it, 0)
                },
                attentionCounts = OrionExternalEffectAttention.values().associateWith { 0 },
                items = emptyList(),
                omittedItems = 0,
                storageAvailable = false
            )
        }

        val counts = OrionExternalEffectState.values().map { state ->
            OrionExternalEffectStateCount(state, entries.count { it.state == state })
        }
        val classified = entries.map { entry ->
            val age = if (now >= entry.updatedAtEpochMillis)
                now - entry.updatedAtEpochMillis else 0L
            val attention = classify(entry.state, age)
            OrionExternalEffectSupervisionItem(
                effectId = entry.identity.effectId,
                taskId = entry.identity.taskId,
                providerId = entry.identity.providerId,
                operationId = entry.identity.operationId,
                state = entry.state,
                attention = attention,
                createdAtEpochMillis = entry.createdAtEpochMillis,
                updatedAtEpochMillis = entry.updatedAtEpochMillis,
                ageMillis = age,
                attemptCount = entry.attemptCount,
                lastErrorCode = entry.lastErrorCode
            )
        }.sortedWith(
            compareByDescending<OrionExternalEffectSupervisionItem> { priority(it.attention) }
                .thenByDescending { it.ageMillis }
                .thenBy { it.effectId }
        )

        val attentionCounts = OrionExternalEffectAttention.values().associateWith { attention ->
            classified.count { it.attention == attention }
        }
        return OrionExternalEffectSupervisionSnapshot(
            generatedAtEpochMillis = now,
            totalEntries = entries.size,
            stateCounts = counts,
            attentionCounts = attentionCounts,
            items = classified.take(limit),
            omittedItems = (classified.size - limit).coerceAtLeast(0),
            storageAvailable = true
        )
    }

    private fun classify(
        state: OrionExternalEffectState,
        ageMillis: Long
    ): OrionExternalEffectAttention = when (state) {
        OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION ->
            OrionExternalEffectAttention.RECONCILIATION_REQUIRED
        OrionExternalEffectState.DISPATCHING ->
            if (ageMillis >= staleDispatchAfterMillis)
                OrionExternalEffectAttention.DISPATCH_STALE_REVIEW_REQUIRED
            else OrionExternalEffectAttention.WAITING
        OrionExternalEffectState.PREPARED ->
            OrionExternalEffectAttention.WAITING
        OrionExternalEffectState.RETRYABLE_FAILURE ->
            OrionExternalEffectAttention.RETRY_REQUIRES_AUTHORIZATION
        OrionExternalEffectState.SUCCEEDED,
        OrionExternalEffectState.TERMINAL_FAILURE,
        OrionExternalEffectState.CANCELLED ->
            OrionExternalEffectAttention.NONE
    }

    private fun priority(attention: OrionExternalEffectAttention): Int = when (attention) {
        OrionExternalEffectAttention.STORAGE_REVIEW_REQUIRED -> 5
        OrionExternalEffectAttention.RECONCILIATION_REQUIRED -> 4
        OrionExternalEffectAttention.DISPATCH_STALE_REVIEW_REQUIRED -> 3
        OrionExternalEffectAttention.RETRY_REQUIRES_AUTHORIZATION -> 2
        OrionExternalEffectAttention.WAITING -> 1
        OrionExternalEffectAttention.NONE -> 0
    }

    companion object {
        const val DEFAULT_STALE_DISPATCH_MILLIS = 5 * 60 * 1000L
        const val DEFAULT_MAX_SNAPSHOT_ITEMS = 100
        const val MAX_SNAPSHOT_ITEMS = 500
    }
}
