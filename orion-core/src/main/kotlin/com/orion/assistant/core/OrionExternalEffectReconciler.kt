package com.orion.assistant.core

/**
 * Read-only reconciliation boundary for a provider adapter.
 *
 * Implementations must use provider-side lookup/idempotency evidence; they
 * must never create, retry, cancel, or otherwise mutate a remote operation.
 * Credentials remain inside the adapter and are not passed through CORE.
 */
interface OrionExternalEffectReconciliationPort {
    /** False unless this adapter can reliably inspect this exact provider operation. */
    fun supports(entry: OrionExternalEffectEntry): Boolean

    /** Returns evidence about the already-dispatched operation; never dispatches it. */
    fun inspect(
        entry: OrionExternalEffectEntry,
        idempotencyKey: String
    ): OrionExternalEffectReconciliation
}

/** Safe default: no provider lookup is configured. */
object OrionDisabledExternalEffectReconciliationPort : OrionExternalEffectReconciliationPort {
    override fun supports(entry: OrionExternalEffectEntry): Boolean = false

    override fun inspect(
        entry: OrionExternalEffectEntry,
        idempotencyKey: String
    ): OrionExternalEffectReconciliation = OrionExternalEffectReconciliation.Indeterminate
}

enum class OrionExternalEffectReconciliationStatus {
    RESOLVED_SUCCEEDED,
    RESOLVED_NOT_APPLIED,
    STILL_UNKNOWN,
    NOT_FOUND,
    NOT_RECONCILABLE,
    INVALID_REQUEST,
    JOURNAL_REJECTED,
    JOURNAL_FAILURE
}

data class OrionExternalEffectReconciliationResult(
    val effectId: String,
    val status: OrionExternalEffectReconciliationStatus,
    val journalResult: OrionExternalEffectJournalResult? = null,
    val state: OrionExternalEffectState? = null
)

data class OrionExternalEffectReconciliationBatch(
    val examined: Int,
    val results: List<OrionExternalEffectReconciliationResult>,
    val morePending: Boolean
)

/**
 * CORE coordinator for uncertain effects.
 *
 * It only inspects UNKNOWN_REQUIRES_RECONCILIATION entries and feeds trusted
 * evidence back into the journal. It has no dispatch method and cannot retry.
 * The default port is disabled, so unresolved effects remain blocked.
 */
class OrionExternalEffectReconciler(
    private val journal: OrionExternalEffectJournal,
    private val reconciliationPort: OrionExternalEffectReconciliationPort =
        OrionDisabledExternalEffectReconciliationPort,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxBatchSize: Int = DEFAULT_BATCH_SIZE
) {
    init {
        require(maxBatchSize in 1..MAX_BATCH_SIZE)
    }

    fun reconcile(effectId: String): OrionExternalEffectReconciliationResult {
        if (!effectId.matches(EFFECT_ID_PATTERN)) {
            return result(effectId, OrionExternalEffectReconciliationStatus.INVALID_REQUEST)
        }

        val entry = try {
            journal.snapshot().firstOrNull { it.identity.effectId == effectId }
        } catch (_: Exception) {
            return result(effectId, OrionExternalEffectReconciliationStatus.JOURNAL_FAILURE)
        } ?: return result(effectId, OrionExternalEffectReconciliationStatus.NOT_FOUND)

        if (entry.state != OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION) {
            return result(
                effectId,
                OrionExternalEffectReconciliationStatus.JOURNAL_REJECTED,
                OrionExternalEffectJournalResult.CONFLICT,
                entry.state
            )
        }

        val configured = runCatching { reconciliationPort.supports(entry) }.getOrDefault(false)
        if (!configured) {
            return result(
                effectId,
                OrionExternalEffectReconciliationStatus.NOT_RECONCILABLE,
                state = entry.state
            )
        }

        // Exceptions and malformed evidence are treated as indeterminate.
        val evidence = runCatching {
            reconciliationPort.inspect(entry, entry.idempotencyKey)
        }.getOrDefault(OrionExternalEffectReconciliation.Indeterminate)

        val now = maxOf(runCatching { clock() }.getOrDefault(0L), entry.updatedAtEpochMillis)
        if (now <= 0) {
            return result(effectId, OrionExternalEffectReconciliationStatus.INVALID_REQUEST)
        }

        val saved = try {
            journal.reconcile(effectId, evidence, now)
        } catch (_: Exception) {
            OrionExternalEffectJournalResult.STORE_ERROR
        }

        if (evidence == OrionExternalEffectReconciliation.Indeterminate) {
            return result(
                effectId,
                if (saved == OrionExternalEffectJournalResult.STORE_ERROR)
                    OrionExternalEffectReconciliationStatus.JOURNAL_FAILURE
                else OrionExternalEffectReconciliationStatus.STILL_UNKNOWN,
                saved,
                OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION
            )
        }

        if (saved != OrionExternalEffectJournalResult.OK) {
            return result(
                effectId,
                if (saved == OrionExternalEffectJournalResult.STORE_ERROR)
                    OrionExternalEffectReconciliationStatus.JOURNAL_FAILURE
                else OrionExternalEffectReconciliationStatus.JOURNAL_REJECTED,
                saved
            )
        }

        val resolved = try {
            journal.snapshot().firstOrNull { it.identity.effectId == effectId }
        } catch (_: Exception) {
            null
        } ?: return result(effectId, OrionExternalEffectReconciliationStatus.JOURNAL_FAILURE)

        return when (resolved.state) {
            OrionExternalEffectState.SUCCEEDED ->
                result(effectId, OrionExternalEffectReconciliationStatus.RESOLVED_SUCCEEDED,
                    saved, resolved.state)
            OrionExternalEffectState.RETRYABLE_FAILURE,
            OrionExternalEffectState.TERMINAL_FAILURE ->
                result(effectId, OrionExternalEffectReconciliationStatus.RESOLVED_NOT_APPLIED,
                    saved, resolved.state)
            else -> result(effectId, OrionExternalEffectReconciliationStatus.JOURNAL_REJECTED,
                OrionExternalEffectJournalResult.CONFLICT, resolved.state)
        }
    }

    /** Processes a bounded, sequential snapshot; no parallel provider lookups are started. */
    fun reconcilePending(limit: Int = maxBatchSize): OrionExternalEffectReconciliationBatch {
        if (limit !in 1..maxBatchSize) {
            return OrionExternalEffectReconciliationBatch(0, emptyList(), false)
        }
        val pending = try {
            journal.snapshot().filter {
                it.state == OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION
            }
        } catch (_: Exception) {
            return OrionExternalEffectReconciliationBatch(
                0,
                listOf(result(
                    "",
                    OrionExternalEffectReconciliationStatus.JOURNAL_FAILURE
                )),
                false
            )
        }

        val selected = pending.take(limit)
        val outcomes = selected.map { reconcile(it.identity.effectId) }
        return OrionExternalEffectReconciliationBatch(
            examined = outcomes.size,
            results = outcomes,
            morePending = pending.size > selected.size
        )
    }

    private fun result(
        effectId: String,
        status: OrionExternalEffectReconciliationStatus,
        journalResult: OrionExternalEffectJournalResult? = null,
        state: OrionExternalEffectState? = null
    ) = OrionExternalEffectReconciliationResult(effectId, status, journalResult, state)

    companion object {
        const val DEFAULT_BATCH_SIZE = 32
        const val MAX_BATCH_SIZE = 128
        private val EFFECT_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
    }
}
