package com.orion.assistant.core

/**
 * Minimal, typed request passed to a future provider adapter.
 * Credentials and approval tokens are deliberately excluded.
 */
data class OrionExternalEffectProviderRequest(
    val identity: OrionExternalEffectIdentity,
    val idempotencyKey: String,
    val requestFields: Map<String, String>
)

/**
 * NotApplied is proof-bearing: the adapter guarantees that the remote effect
 * was not applied. Exceptions and timeouts are never converted to NotApplied.
 */
sealed class OrionExternalEffectProviderResult {
    data class Applied(
        val receiptSha256: String,
        val providerOperationRef: String?
    ) : OrionExternalEffectProviderResult()

    data class NotApplied(val errorCode: String) : OrionExternalEffectProviderResult()
    data class Unknown(val errorCode: String) : OrionExternalEffectProviderResult()

    /** The adapter guarantees that no provider call was made. */
    data object Disabled : OrionExternalEffectProviderResult()
}

/**
 * Extension point only. No concrete provider implementation or registration
 * is included in this repository change.
 */
interface OrionExternalEffectExecutionPort {
    /** False means execute() must not be called. */
    val isConfigured: Boolean

    fun execute(request: OrionExternalEffectProviderRequest): OrionExternalEffectProviderResult
}

/** Safe default: no network or other external operation can be performed. */
object OrionDisabledExternalEffectExecutionPort : OrionExternalEffectExecutionPort {
    override val isConfigured: Boolean = false

    override fun execute(
        request: OrionExternalEffectProviderRequest
    ): OrionExternalEffectProviderResult = OrionExternalEffectProviderResult.Disabled
}

enum class OrionExternalEffectDispatchStatus {
    SUCCEEDED,
    RETRYABLE_FAILURE,
    TERMINAL_FAILURE,
    EXECUTION_DISABLED,
    INVALID_REQUEST,
    ALREADY_SUCCEEDED,
    ALREADY_IN_PROGRESS,
    RECONCILIATION_REQUIRED,
    JOURNAL_REJECTED,
    JOURNAL_FAILURE,
    RESULT_PERSISTENCE_REQUIRED
}

data class OrionExternalEffectDispatchResult(
    val status: OrionExternalEffectDispatchStatus,
    val journalResult: OrionExternalEffectJournalResult? = null,
    val state: OrionExternalEffectState? = null
)

/**
 * CORE sequencing boundary for external effects.
 *
 * The dispatcher persists PREPARED before it can invoke an execution port,
 * then relies on the journal's action-bound authorization check and atomic
 * PREPARED/RETRYABLE_FAILURE -> DISPATCHING claim. Existing in-flight or
 * completed entries are never dispatched a second time.
 *
 * The default port is disabled. No concrete provider is wired by this class.
 */
class OrionExternalEffectDispatcher(
    private val journal: OrionExternalEffectJournal,
    private val executionPort: OrionExternalEffectExecutionPort =
        OrionDisabledExternalEffectExecutionPort,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun dispatch(
        identity: OrionExternalEffectIdentity,
        authorizationRef: String,
        requestFields: Map<String, String>
    ): OrionExternalEffectDispatchResult {
        if (!identity.isValid()) {
            return result(OrionExternalEffectDispatchStatus.INVALID_REQUEST)
        }
        // Snapshot caller-owned input once so the fingerprint and adapter see
        // exactly the same values, even if the original map is mutable.
        val canonicalFields = try { requestFields.toMap() } catch (_: Exception) {
            return result(OrionExternalEffectDispatchStatus.INVALID_REQUEST)
        }
        val requestSha256 = OrionExternalEffectFingerprint.sha256(canonicalFields)
            ?: return result(OrionExternalEffectDispatchStatus.INVALID_REQUEST)
        if (requestSha256 != identity.requestSha256) {
            return result(OrionExternalEffectDispatchStatus.INVALID_REQUEST)
        }

        val existing = try {
            journal.snapshot().firstOrNull { it.identity.effectId == identity.effectId }
        } catch (_: Exception) {
            return result(OrionExternalEffectDispatchStatus.JOURNAL_FAILURE)
        }
        if (existing != null) {
            if (existing.identity != identity ||
                existing.idempotencyKey != identity.idempotencyKey() ||
                existing.authorizationRef != authorizationRef
            ) {
                return result(
                    OrionExternalEffectDispatchStatus.JOURNAL_REJECTED,
                    OrionExternalEffectJournalResult.CONFLICT,
                    existing.state
                )
            }
            when (existing.state) {
                OrionExternalEffectState.SUCCEEDED ->
                    return result(OrionExternalEffectDispatchStatus.ALREADY_SUCCEEDED,
                        state = existing.state)
                OrionExternalEffectState.DISPATCHING ->
                    return result(OrionExternalEffectDispatchStatus.ALREADY_IN_PROGRESS,
                        state = existing.state)
                OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION ->
                    return result(OrionExternalEffectDispatchStatus.RECONCILIATION_REQUIRED,
                        state = existing.state)
                OrionExternalEffectState.TERMINAL_FAILURE,
                OrionExternalEffectState.CANCELLED ->
                    return result(OrionExternalEffectDispatchStatus.JOURNAL_REJECTED,
                        OrionExternalEffectJournalResult.CONFLICT, existing.state)
                OrionExternalEffectState.PREPARED,
                OrionExternalEffectState.RETRYABLE_FAILURE -> Unit
            }
        }

        val prepared = journal.prepare(identity, authorizationRef, clock())
        if (prepared != OrionExternalEffectJournalResult.OK) {
            return result(
                if (prepared == OrionExternalEffectJournalResult.STORE_ERROR)
                    OrionExternalEffectDispatchStatus.JOURNAL_FAILURE
                else OrionExternalEffectDispatchStatus.JOURNAL_REJECTED,
                prepared
            )
        }

        val preparedEntry = try {
            journal.snapshot().firstOrNull { it.identity.effectId == identity.effectId }
        } catch (_: Exception) {
            null
        } ?: return result(OrionExternalEffectDispatchStatus.JOURNAL_FAILURE)

        if (preparedEntry.identity != identity ||
            preparedEntry.authorizationRef != authorizationRef
        ) {
            return result(
                OrionExternalEffectDispatchStatus.JOURNAL_REJECTED,
                OrionExternalEffectJournalResult.CONFLICT,
                preparedEntry.state
            )
        }

        // Leave a durable PREPARED/RETRYABLE_FAILURE intent when no adapter
        // is registered; do not claim it or contact an external system.
        val portConfigured = runCatching { executionPort.isConfigured }.getOrDefault(false)
        if (!portConfigured) {
            return result(
                OrionExternalEffectDispatchStatus.EXECUTION_DISABLED,
                state = preparedEntry.state
            )
        }

        val claimAt = maxOf(clock(), preparedEntry.updatedAtEpochMillis)
        val claimed = journal.claimForDispatch(identity.effectId, claimAt)
        if (claimed != OrionExternalEffectJournalResult.OK) {
            return result(
                if (claimed == OrionExternalEffectJournalResult.STORE_ERROR)
                    OrionExternalEffectDispatchStatus.JOURNAL_FAILURE
                else OrionExternalEffectDispatchStatus.JOURNAL_REJECTED,
                claimed
            )
        }

        val dispatchingEntry = try {
            journal.snapshot().firstOrNull { it.identity.effectId == identity.effectId }
        } catch (_: Exception) {
            null
        } ?: run {
            // The claim succeeded but no provider call has started. Attempt to
            // persist this local no-apply fact rather than leave a false in-flight
            // record; if storage is unavailable, recovery still fails closed.
            val localFailure = journal.markRetryableFailure(
                identity.effectId,
                "DISPATCH_CONTEXT_UNAVAILABLE",
                OrionExternalEffectNoApplyEvidence.LOCAL_FAILURE_BEFORE_PROVIDER_CALL,
                maxOf(clock(), claimAt)
            )
            return result(OrionExternalEffectDispatchStatus.JOURNAL_FAILURE, localFailure)
        }

        if (dispatchingEntry.state != OrionExternalEffectState.DISPATCHING) {
            return result(
                OrionExternalEffectDispatchStatus.JOURNAL_REJECTED,
                OrionExternalEffectJournalResult.CONFLICT,
                dispatchingEntry.state
            )
        }

        val providerResult = try {
            executionPort.execute(
                OrionExternalEffectProviderRequest(
                    identity = identity,
                    idempotencyKey = dispatchingEntry.idempotencyKey,
                    requestFields = canonicalFields
                )
            )
        } catch (_: Exception) {
            // Once execute() has been entered, an exception is ambiguous.
            OrionExternalEffectProviderResult.Unknown("PROVIDER_EXCEPTION")
        }

        val now = maxOf(clock(), dispatchingEntry.updatedAtEpochMillis)
        return when (providerResult) {
            is OrionExternalEffectProviderResult.Applied -> {
                val receiptValid = providerResult.receiptSha256.matches(Regex("[a-f0-9]{64}"))
                val operationRefValid = providerResult.providerOperationRef == null ||
                    providerResult.providerOperationRef.matches(Regex("[A-Za-z0-9][A-Za-z0-9_.:/-]{0,255}"))
                if (!receiptValid || !operationRefValid) {
                    val unknown = journal.markUnknown(identity.effectId, "PROVIDER_RECEIPT_INVALID", now)
                    return result(OrionExternalEffectDispatchStatus.RECONCILIATION_REQUIRED, unknown,
                        if (unknown == OrionExternalEffectJournalResult.OK)
                            OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION else null)
                }
                val saved = journal.markSucceeded(
                    identity.effectId,
                    providerResult.receiptSha256,
                    providerResult.providerOperationRef,
                    now
                )
                if (saved == OrionExternalEffectJournalResult.OK) {
                    result(OrionExternalEffectDispatchStatus.SUCCEEDED, saved,
                        OrionExternalEffectState.SUCCEEDED)
                } else {
                    // A remote success without a durable local receipt must
                    // be reconciled; it must never be reported as completed.
                    result(OrionExternalEffectDispatchStatus.RESULT_PERSISTENCE_REQUIRED, saved,
                        OrionExternalEffectState.DISPATCHING)
                }
            }
            is OrionExternalEffectProviderResult.NotApplied -> {
                val saved = journal.markRetryableFailure(
                    identity.effectId,
                    if (providerResult.errorCode.matches(Regex("[A-Z][A-Z0-9_]{1,63}")))
                        providerResult.errorCode else "PROVIDER_NOT_APPLIED",
                    OrionExternalEffectNoApplyEvidence.PROVIDER_CONFIRMED_NOT_APPLIED,
                    now
                )
                if (saved != OrionExternalEffectJournalResult.OK) {
                    result(OrionExternalEffectDispatchStatus.JOURNAL_FAILURE, saved)
                } else if (dispatchingEntry.attemptCount >= OrionExternalEffectEntry.MAX_ATTEMPTS) {
                    result(OrionExternalEffectDispatchStatus.TERMINAL_FAILURE, saved,
                        OrionExternalEffectState.TERMINAL_FAILURE)
                } else {
                    result(OrionExternalEffectDispatchStatus.RETRYABLE_FAILURE, saved,
                        OrionExternalEffectState.RETRYABLE_FAILURE)
                }
            }
            is OrionExternalEffectProviderResult.Unknown -> {
                val safeErrorCode = if (providerResult.errorCode.matches(Regex("[A-Z][A-Z0-9_]{1,63}")))
                    providerResult.errorCode else "PROVIDER_RESULT_INVALID"
                val saved = journal.markUnknown(identity.effectId, safeErrorCode, now)
                result(
                    OrionExternalEffectDispatchStatus.RECONCILIATION_REQUIRED,
                    saved,
                    if (saved == OrionExternalEffectJournalResult.OK)
                        OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION else null
                )
            }
            OrionExternalEffectProviderResult.Disabled -> {
                val saved = journal.markRetryableFailure(
                    identity.effectId,
                    "EXECUTION_PORT_DISABLED",
                    OrionExternalEffectNoApplyEvidence.LOCAL_FAILURE_BEFORE_PROVIDER_CALL,
                    now
                )
                if (saved != OrionExternalEffectJournalResult.OK) {
                    result(OrionExternalEffectDispatchStatus.JOURNAL_FAILURE, saved)
                } else if (dispatchingEntry.attemptCount >= OrionExternalEffectEntry.MAX_ATTEMPTS) {
                    result(OrionExternalEffectDispatchStatus.EXECUTION_DISABLED, saved,
                        OrionExternalEffectState.TERMINAL_FAILURE)
                } else {
                    result(OrionExternalEffectDispatchStatus.EXECUTION_DISABLED, saved,
                        OrionExternalEffectState.RETRYABLE_FAILURE)
                }
            }
        }
    }

    private fun result(
        status: OrionExternalEffectDispatchStatus,
        journalResult: OrionExternalEffectJournalResult? = null,
        state: OrionExternalEffectState? = null
    ) = OrionExternalEffectDispatchResult(status, journalResult, state)
}
