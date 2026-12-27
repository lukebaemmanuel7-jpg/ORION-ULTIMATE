package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Durable identity of one logical external effect.
 *
 * effectId must be created by trusted orchestration and reused on recovery.
 * It must not be generated afresh for a retry.
 */
data class OrionExternalEffectIdentity(
    val taskId: String,
    val effectId: String,
    val providerId: String,
    val operationId: String,
    val requestSha256: String
) {
    fun isValid(): Boolean =
        taskId.matches(TASK_ID_PATTERN) &&
            effectId.matches(EFFECT_ID_PATTERN) &&
            providerId.matches(PROVIDER_ID_PATTERN) &&
            operationId.matches(OPERATION_ID_PATTERN) &&
            requestSha256.matches(SHA256_PATTERN)

    /** Stable across retries and process restarts for the same logical request. */
    fun idempotencyKey(): String? {
        if (!isValid()) return null
        val digest = MessageDigest.getInstance("SHA-256")
        listOf("ORION_EXTERNAL_EFFECT_V1", taskId, effectId, providerId, operationId, requestSha256)
            .forEach { field ->
                val bytes = field.toByteArray(StandardCharsets.UTF_8)
                digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
                digest.update(bytes)
            }
        return "orion-effect-v1-" + digest.digest().toHex()
    }

    companion object {
        private val TASK_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
        private val EFFECT_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
        private val PROVIDER_ID_PATTERN = Regex("[a-z][a-z0-9_.-]{1,63}")
        private val OPERATION_ID_PATTERN = Regex("[a-z][a-z0-9_.-]{1,95}")
        private val SHA256_PATTERN = Regex("[a-f0-9]{64}")
    }
}

/** Canonical, length-prefixed digest for a bounded map of already-normalized arguments. */
object OrionExternalEffectFingerprint {
    fun sha256(fields: Map<String, String>): String? {
        if (fields.size > MAX_FIELDS || fields.any { (key, value) ->
                key.isBlank() || key.length > MAX_KEY_CHARS || value.length > MAX_VALUE_CHARS
            }) return null
        val digest = MessageDigest.getInstance("SHA-256")
        fields.toSortedMap().forEach { (key, value) ->
            listOf(key, value).forEach { field ->
                val bytes = field.toByteArray(StandardCharsets.UTF_8)
                digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
                digest.update(bytes)
            }
        }
        return digest.digest().toHex()
    }

    private const val MAX_FIELDS = 64
    private const val MAX_KEY_CHARS = 128
    private const val MAX_VALUE_CHARS = 16_384
}

/**
 * UNKNOWN_REQUIRES_RECONCILIATION is deliberately not dispatchable.
 * It can leave that state only after trusted provider evidence is evaluated.
 */
enum class OrionExternalEffectState {
    PREPARED,
    DISPATCHING,
    SUCCEEDED,
    RETRYABLE_FAILURE,
    TERMINAL_FAILURE,
    UNKNOWN_REQUIRES_RECONCILIATION,
    CANCELLED
}

data class OrionExternalEffectEntry(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val identity: OrionExternalEffectIdentity,
    val idempotencyKey: String,
    val state: OrionExternalEffectState,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val version: Long = 0,
    val attemptCount: Int = 0,
    /** Opaque reference to a separately verified, action-bound approval. */
    val authorizationRef: String,
    val providerOperationRef: String? = null,
    val receiptSha256: String? = null,
    val lastErrorCode: String? = null
) {
    fun isValid(): Boolean {
        if (schemaVersion != CURRENT_SCHEMA_VERSION || !identity.isValid() ||
            idempotencyKey != identity.idempotencyKey() ||
            createdAtEpochMillis <= 0 || updatedAtEpochMillis < createdAtEpochMillis ||
            version < 0 || attemptCount !in 0..MAX_ATTEMPTS ||
            !authorizationRef.matches(AUTHORIZATION_REF_PATTERN) ||
            (providerOperationRef != null && !providerOperationRef.matches(PROVIDER_REF_PATTERN)) ||
            (receiptSha256 != null && !receiptSha256.matches(SHA256_PATTERN)) ||
            (lastErrorCode != null && !lastErrorCode.matches(ERROR_CODE_PATTERN))
        ) return false

        return when (state) {
            OrionExternalEffectState.PREPARED ->
                attemptCount == 0 && providerOperationRef == null && receiptSha256 == null
            OrionExternalEffectState.DISPATCHING ->
                attemptCount in 1..MAX_ATTEMPTS && receiptSha256 == null
            OrionExternalEffectState.SUCCEEDED ->
                attemptCount in 1..MAX_ATTEMPTS && receiptSha256 != null
            OrionExternalEffectState.RETRYABLE_FAILURE ->
                attemptCount in 1..MAX_ATTEMPTS && receiptSha256 == null && lastErrorCode != null
            OrionExternalEffectState.TERMINAL_FAILURE ->
                receiptSha256 == null && lastErrorCode != null
            OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION ->
                attemptCount in 1..MAX_ATTEMPTS && receiptSha256 == null && lastErrorCode != null
            OrionExternalEffectState.CANCELLED ->
                receiptSha256 == null
        }
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val MAX_ATTEMPTS = 12
        private val AUTHORIZATION_REF_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,159}")
        private val PROVIDER_REF_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:/-]{0,255}")
        private val SHA256_PATTERN = Regex("[a-f0-9]{64}")
        private val ERROR_CODE_PATTERN = Regex("[A-Z][A-Z0-9_]{1,63}")
    }
}

/** Atomic persistence boundary. Implementations must encrypt records at rest. */
interface OrionExternalEffectJournalStore {
    fun loadAll(): List<OrionExternalEffectEntry>
    fun get(effectId: String): OrionExternalEffectEntry?

    /**
     * Atomically insert when absent. Existing identical identity/key is
     * returned as EXISTING; a different request under the same effectId conflicts.
     */
    fun insertIfAbsent(entry: OrionExternalEffectEntry, maxEntries: Int): OrionExternalEffectInsertResult

    /**
     * Atomic compare-and-set. expectedVersion and expectedState must both match;
     * successful replacement must persist the complete new entry before returning true.
     */
    fun compareAndSet(
        effectId: String,
        expectedVersion: Long,
        expectedState: OrionExternalEffectState,
        replacement: OrionExternalEffectEntry
    ): Boolean
}

enum class OrionExternalEffectInsertResult { INSERTED, EXISTING, CONFLICT, LIMIT_REACHED, STORE_ERROR }

enum class OrionExternalEffectJournalResult {
    OK, NOT_FOUND, INVALID, CONFLICT, NOT_AUTHORIZED, STORE_ERROR, LIMIT_REACHED
}

/** Provider evidence is supplied only by a trusted provider adapter/reconciler. */
sealed class OrionExternalEffectReconciliation {
    data class Applied(
        val providerOperationRef: String?,
        val receiptSha256: String
    ) : OrionExternalEffectReconciliation()

    data class NotApplied(val errorCode: String) : OrionExternalEffectReconciliation()
    data object Indeterminate : OrionExternalEffectReconciliation()
}

/** Explicit evidence required before an in-flight effect may become retryable. */
enum class OrionExternalEffectNoApplyEvidence {
    LOCAL_FAILURE_BEFORE_PROVIDER_CALL,
    PROVIDER_CONFIRMED_NOT_APPLIED
}

fun interface OrionExternalEffectAuthorizationVerifier {
    /** Must re-check the action-bound approval and current permissions; default is deny. */
    fun isStillAuthorized(entry: OrionExternalEffectEntry): Boolean
}

/**
 * CORE-owned state machine. It never calls a provider.
 *
 * Store compare-and-set is the cross-instance/process concurrency boundary;
 * synchronization here only protects this in-memory coordinator instance.
 */
class OrionExternalEffectJournal(
    private val store: OrionExternalEffectJournalStore,
    private val authorizationVerifier: OrionExternalEffectAuthorizationVerifier =
        OrionExternalEffectAuthorizationVerifier { false },
    private val capacity: Int = DEFAULT_CAPACITY,
    private val maxAttempts: Int = OrionExternalEffectEntry.MAX_ATTEMPTS
) {
    init {
        require(capacity in 1..MAX_CAPACITY)
        require(maxAttempts in 1..OrionExternalEffectEntry.MAX_ATTEMPTS)
        val loaded = store.loadAll()
        require(loaded.size <= capacity)
        require(loaded.map { it.identity.effectId }.distinct().size == loaded.size)
        require(loaded.all { it.isValid() })
    }

    @Synchronized
    fun prepare(
        identity: OrionExternalEffectIdentity,
        authorizationRef: String,
        nowEpochMillis: Long
    ): OrionExternalEffectJournalResult {
        if (!identity.isValid() || nowEpochMillis <= 0 ||
            !authorizationRef.matches(AUTHORIZATION_REF_PATTERN)
        ) return OrionExternalEffectJournalResult.INVALID

        val key = identity.idempotencyKey()
            ?: return OrionExternalEffectJournalResult.INVALID
        val existing = try {
            store.get(identity.effectId)
        } catch (_: Exception) {
            return OrionExternalEffectJournalResult.STORE_ERROR
        }
        if (existing != null) {
            return if (existing.identity == identity && existing.idempotencyKey == key)
                OrionExternalEffectJournalResult.OK
            else OrionExternalEffectJournalResult.CONFLICT
        }

        val count = try { store.loadAll().size } catch (_: Exception) {
            return OrionExternalEffectJournalResult.STORE_ERROR
        }
        if (count >= capacity) return OrionExternalEffectJournalResult.LIMIT_REACHED
        val entry = OrionExternalEffectEntry(
            identity = identity,
            idempotencyKey = key,
            state = OrionExternalEffectState.PREPARED,
            createdAtEpochMillis = nowEpochMillis,
            updatedAtEpochMillis = nowEpochMillis,
            authorizationRef = authorizationRef
        )
        if (!entry.isValid()) return OrionExternalEffectJournalResult.INVALID
        return when (runCatching { store.insertIfAbsent(entry, capacity) }
            .getOrDefault(OrionExternalEffectInsertResult.STORE_ERROR)) {
            OrionExternalEffectInsertResult.INSERTED,
            OrionExternalEffectInsertResult.EXISTING -> {
                val saved = runCatching { store.get(identity.effectId) }.getOrNull()
                if (saved?.identity == identity && saved.idempotencyKey == key)
                    OrionExternalEffectJournalResult.OK
                else OrionExternalEffectJournalResult.CONFLICT
            }
            OrionExternalEffectInsertResult.CONFLICT -> OrionExternalEffectJournalResult.CONFLICT
            OrionExternalEffectInsertResult.LIMIT_REACHED -> OrionExternalEffectJournalResult.LIMIT_REACHED
            OrionExternalEffectInsertResult.STORE_ERROR -> OrionExternalEffectJournalResult.STORE_ERROR
        }
    }

    /** Claims PREPARED or proven-not-applied RETRYABLE_FAILURE entries only. */
    @Synchronized
    fun claimForDispatch(effectId: String, nowEpochMillis: Long): OrionExternalEffectJournalResult {
        if (!effectId.matches(EFFECT_ID_PATTERN) || nowEpochMillis <= 0)
            return OrionExternalEffectJournalResult.INVALID
        val current = load(effectId) ?: return lookupFailure(effectId)
        if (current.state !in setOf(
                OrionExternalEffectState.PREPARED,
                OrionExternalEffectState.RETRYABLE_FAILURE
            ) || current.attemptCount >= maxAttempts ||
            nowEpochMillis < current.updatedAtEpochMillis
        ) return OrionExternalEffectJournalResult.CONFLICT
        val authorized = runCatching { authorizationVerifier.isStillAuthorized(current) }.getOrDefault(false)
        if (!authorized) return OrionExternalEffectJournalResult.NOT_AUTHORIZED
        val replacement = current.copy(
            state = OrionExternalEffectState.DISPATCHING,
            updatedAtEpochMillis = nowEpochMillis,
            version = current.version + 1,
            attemptCount = current.attemptCount + 1,
            lastErrorCode = null
        )
        return persistTransition(current, replacement)
    }

    /** A provider success is terminal only after a verifiable receipt digest is present. */
    @Synchronized
    fun markSucceeded(
        effectId: String,
        receiptSha256: String,
        providerOperationRef: String?,
        nowEpochMillis: Long
    ): OrionExternalEffectJournalResult {
        if (!receiptSha256.matches(SHA256_PATTERN) ||
            (providerOperationRef != null && !providerOperationRef.matches(PROVIDER_REF_PATTERN)) ||
            nowEpochMillis <= 0
        ) return OrionExternalEffectJournalResult.INVALID
        val current = load(effectId) ?: return lookupFailure(effectId)
        if (current.state == OrionExternalEffectState.SUCCEEDED) {
            return if (current.receiptSha256 == receiptSha256 &&
                current.providerOperationRef == providerOperationRef
            ) OrionExternalEffectJournalResult.OK else OrionExternalEffectJournalResult.CONFLICT
        }
        if (current.state !in setOf(
                OrionExternalEffectState.DISPATCHING,
                OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION
            ) || nowEpochMillis < current.updatedAtEpochMillis
        ) return OrionExternalEffectJournalResult.CONFLICT
        return persistTransition(current, current.copy(
            state = OrionExternalEffectState.SUCCEEDED,
            updatedAtEpochMillis = nowEpochMillis,
            version = current.version + 1,
            providerOperationRef = providerOperationRef,
            receiptSha256 = receiptSha256,
            lastErrorCode = null
        ))
    }

    /** Only trusted evidence that no remote effect occurred permits a retry. */
    @Synchronized
    fun markRetryableFailure(
        effectId: String,
        errorCode: String,
        evidence: OrionExternalEffectNoApplyEvidence,
        nowEpochMillis: Long
    ): OrionExternalEffectJournalResult {
        if (!errorCode.matches(ERROR_CODE_PATTERN) || nowEpochMillis <= 0)
            return OrionExternalEffectJournalResult.INVALID
        val current = load(effectId) ?: return lookupFailure(effectId)
        if (current.state != OrionExternalEffectState.DISPATCHING ||
            nowEpochMillis < current.updatedAtEpochMillis
        ) return OrionExternalEffectJournalResult.CONFLICT
        // The evidence enum makes the caller's proof obligation explicit; it is
        // not a free-form provider error or an exception message.
        if (evidence != OrionExternalEffectNoApplyEvidence.LOCAL_FAILURE_BEFORE_PROVIDER_CALL &&
            evidence != OrionExternalEffectNoApplyEvidence.PROVIDER_CONFIRMED_NOT_APPLIED
        ) return OrionExternalEffectJournalResult.CONFLICT
        return persistTransition(current, current.copy(
            state = if (current.attemptCount >= maxAttempts) OrionExternalEffectState.TERMINAL_FAILURE
                        else OrionExternalEffectState.RETRYABLE_FAILURE,
            updatedAtEpochMillis = nowEpochMillis,
            version = current.version + 1,
            lastErrorCode = errorCode
        ))
    }

    /** A timeout/crash/ambiguous provider response must enter this state, never retry directly. */
    @Synchronized
    fun markUnknown(
        effectId: String,
        errorCode: String,
        nowEpochMillis: Long
    ): OrionExternalEffectJournalResult {
        if (!errorCode.matches(ERROR_CODE_PATTERN) || nowEpochMillis <= 0)
            return OrionExternalEffectJournalResult.INVALID
        val current = load(effectId) ?: return lookupFailure(effectId)
        if (current.state == OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION)
            return OrionExternalEffectJournalResult.OK
        if (current.state != OrionExternalEffectState.DISPATCHING ||
            nowEpochMillis < current.updatedAtEpochMillis
        ) return OrionExternalEffectJournalResult.CONFLICT
        return persistTransition(current, current.copy(
            state = OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION,
            updatedAtEpochMillis = nowEpochMillis,
            version = current.version + 1,
            lastErrorCode = errorCode
        ))
    }

    /** Resolves an unknown result only from trusted provider reconciliation evidence. */
    @Synchronized
    fun reconcile(
        effectId: String,
        result: OrionExternalEffectReconciliation,
        nowEpochMillis: Long
    ): OrionExternalEffectJournalResult {
        if (nowEpochMillis <= 0) return OrionExternalEffectJournalResult.INVALID
        val current = load(effectId) ?: return lookupFailure(effectId)
        if (current.state != OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION ||
            nowEpochMillis < current.updatedAtEpochMillis
        ) return OrionExternalEffectJournalResult.CONFLICT
        return when (result) {
            is OrionExternalEffectReconciliation.Applied ->
                markSucceeded(effectId, result.receiptSha256, result.providerOperationRef, nowEpochMillis)
            is OrionExternalEffectReconciliation.NotApplied -> {
                if (!result.errorCode.matches(ERROR_CODE_PATTERN))
                    return OrionExternalEffectJournalResult.INVALID
                persistTransition(current, current.copy(
                    state = if (current.attemptCount >= maxAttempts) OrionExternalEffectState.TERMINAL_FAILURE
                        else OrionExternalEffectState.RETRYABLE_FAILURE,
                    updatedAtEpochMillis = nowEpochMillis,
                    version = current.version + 1,
                    lastErrorCode = result.errorCode
                ))
            }
            OrionExternalEffectReconciliation.Indeterminate -> OrionExternalEffectJournalResult.CONFLICT
        }
    }

    /** Terminal rejection is allowed only before any provider dispatch. */
    @Synchronized
    fun markTerminalFailure(
        effectId: String,
        errorCode: String,
        nowEpochMillis: Long
    ): OrionExternalEffectJournalResult {
        if (!errorCode.matches(ERROR_CODE_PATTERN) || nowEpochMillis <= 0)
            return OrionExternalEffectJournalResult.INVALID
        val current = load(effectId) ?: return lookupFailure(effectId)
        if (current.state !in setOf(
                OrionExternalEffectState.PREPARED,
                OrionExternalEffectState.RETRYABLE_FAILURE
            ) || nowEpochMillis < current.updatedAtEpochMillis
        ) return OrionExternalEffectJournalResult.CONFLICT
        return persistTransition(current, current.copy(
            state = OrionExternalEffectState.TERMINAL_FAILURE,
            updatedAtEpochMillis = nowEpochMillis,
            version = current.version + 1,
            lastErrorCode = errorCode
        ))
    }

    /** Cancellation is safe only while the effect has never been dispatched. */
    @Synchronized
    fun cancel(effectId: String, nowEpochMillis: Long): OrionExternalEffectJournalResult {
        if (nowEpochMillis <= 0) return OrionExternalEffectJournalResult.INVALID
        val current = load(effectId) ?: return lookupFailure(effectId)
        if (current.state != OrionExternalEffectState.PREPARED ||
            nowEpochMillis < current.updatedAtEpochMillis
        ) return OrionExternalEffectJournalResult.CONFLICT
        return persistTransition(current, current.copy(
            state = OrionExternalEffectState.CANCELLED,
            updatedAtEpochMillis = nowEpochMillis,
            version = current.version + 1
        ))
    }

    @Synchronized
    fun snapshot(): List<OrionExternalEffectEntry> =
        runCatching { store.loadAll().sortedWith(compareBy<OrionExternalEffectEntry> { it.createdAtEpochMillis }
            .thenBy { it.identity.effectId }) }.getOrElse {
            throw IllegalStateException("Impossible de lire le journal des effets externes.", it)
        }

    private fun load(effectId: String): OrionExternalEffectEntry? =
        try { store.get(effectId) } catch (_: Exception) { null }

    private fun lookupFailure(effectId: String): OrionExternalEffectJournalResult =
        if (runCatching { store.get(effectId) }.isFailure) OrionExternalEffectJournalResult.STORE_ERROR
        else OrionExternalEffectJournalResult.NOT_FOUND

    private fun persistTransition(
        current: OrionExternalEffectEntry,
        replacement: OrionExternalEffectEntry
    ): OrionExternalEffectJournalResult {
        if (!replacement.isValid() || replacement.identity != current.identity ||
            replacement.idempotencyKey != current.idempotencyKey ||
            replacement.version != current.version + 1
        ) return OrionExternalEffectJournalResult.INVALID
        val saved = runCatching {
            store.compareAndSet(
                current.identity.effectId,
                current.version,
                current.state,
                replacement
            )
        }.getOrDefault(false)
        if (!saved) return OrionExternalEffectJournalResult.STORE_ERROR
        return OrionExternalEffectJournalResult.OK
    }

    companion object {
        const val DEFAULT_CAPACITY = 4096
        const val MAX_CAPACITY = 65_536
        private val EFFECT_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
        private val AUTHORIZATION_REF_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,159}")
        private val PROVIDER_REF_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:/-]{0,255}")
        private val SHA256_PATTERN = Regex("[a-f0-9]{64}")
        private val ERROR_CODE_PATTERN = Regex("[A-Z][A-Z0-9_]{1,63}")
    }
}

private fun ByteArray.toHex(): String =
    joinToString("") { byte -> "%02x".format(byte) }
