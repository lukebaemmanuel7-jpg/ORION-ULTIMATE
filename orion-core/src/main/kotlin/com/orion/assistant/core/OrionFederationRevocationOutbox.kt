package com.orion.assistant.core

import java.security.MessageDigest
import java.util.UUID

enum class OrionFederationRevocationDeliveryState {
    PENDING, IN_FLIGHT, ACKNOWLEDGED, REJECTED, CONFLICT, EXHAUSTED
}

data class OrionFederationRevocationOutboxEntry(
    val eventId: String,
    val targetDeviceId: String,
    val targetSigningKeyId: String,
    val responderDeviceId: String,
    val registryVersion: Long,
    val createdAtEpochSeconds: Long,
    val updatedAtEpochSeconds: Long,
    val nextAttemptAtEpochSeconds: Long,
    val attempts: Int,
    val state: OrionFederationRevocationDeliveryState,
    val eventBytes: ByteArray,
    val eventSha256: String,
    val lastErrorCode: String? = null,
    val ackBytes: ByteArray? = null,
    val leaseId: String? = null
) {
    fun hasValidPayload(): Boolean =
        eventId.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) &&
            targetDeviceId.matches(Regex("[A-Za-z0-9._-]{8,80}")) &&
            targetSigningKeyId.matches(Regex("[a-f0-9]{64}")) &&
            responderDeviceId.matches(Regex("[A-Za-z0-9._-]{8,80}")) &&
            registryVersion > 0 && createdAtEpochSeconds > 0 &&
            updatedAtEpochSeconds >= createdAtEpochSeconds &&
            nextAttemptAtEpochSeconds >= createdAtEpochSeconds && attempts in 0..MAX_ATTEMPTS &&
            eventBytes.isNotEmpty() && eventBytes.size <= OrionFederationRevocationJsonCodec.MAX_BYTES &&
            eventSha256 == sha256(eventBytes) &&
            runCatching {
                val event = OrionFederationRevocationJsonCodec.decode(eventBytes)
                event.eventId == eventId && event.targetDeviceId == targetDeviceId &&
                    event.targetSigningKeyId == targetSigningKeyId &&
                    event.registryVersion == registryVersion
            }.getOrDefault(false) &&
            (ackBytes == null || (ackBytes.isNotEmpty() &&
                ackBytes.size <= OrionFederationRevocationAckJsonCodec.MAX_BYTES)) &&
            (lastErrorCode == null || lastErrorCode.matches(Regex("[A-Z][A-Z0-9_]{1,63}"))) &&
            stateMetadataIsValid()

    private fun stateMetadataIsValid(): Boolean = when (state) {
        OrionFederationRevocationDeliveryState.PENDING ->
            ackBytes == null && leaseId == null && attempts < MAX_ATTEMPTS &&
                nextAttemptAtEpochSeconds >= updatedAtEpochSeconds
        OrionFederationRevocationDeliveryState.IN_FLIGHT ->
            ackBytes == null && leaseId?.matches(LEASE_ID_PATTERN) == true &&
                attempts < MAX_ATTEMPTS &&
                nextAttemptAtEpochSeconds <= updatedAtEpochSeconds
        OrionFederationRevocationDeliveryState.ACKNOWLEDGED ->
            ackBytes != null && leaseId == null
        OrionFederationRevocationDeliveryState.REJECTED,
        OrionFederationRevocationDeliveryState.CONFLICT ->
            ackBytes != null && leaseId == null && lastErrorCode != null
        OrionFederationRevocationDeliveryState.EXHAUSTED ->
            ackBytes == null && leaseId == null && attempts == MAX_ATTEMPTS && lastErrorCode != null
    }

    fun detachedCopy() = copy(eventBytes = eventBytes.copyOf(), ackBytes = ackBytes?.copyOf())

    companion object {
        const val MAX_ATTEMPTS = 8
        private val LEASE_ID_PATTERN = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

data class OrionFederationRevocationDeliveryClaim(
    val eventId: String,
    val exactEventBytes: ByteArray,
    val leaseId: String
) {
    fun detachedCopy() = copy(exactEventBytes = exactEventBytes.copyOf())
}

interface OrionFederationRevocationOutboxStore {
    /** Must atomically persist the complete immutable event and mutable delivery metadata. */
    fun loadAll(): List<OrionFederationRevocationOutboxEntry>
    fun put(entry: OrionFederationRevocationOutboxEntry): Boolean
    /** Persist exact authenticated ACK evidence before its outbox row can be removed. */
    fun archiveAcknowledged(entry: OrionFederationRevocationOutboxEntry): Boolean
    /** Confirm the exact ACK bytes are durably present in the archive. */
    fun hasArchivedAcknowledgement(entry: OrionFederationRevocationOutboxEntry): Boolean
    fun remove(eventId: String): Boolean
}

enum class OrionFederationRevocationOutboxResult {
    OK, NOT_FOUND, INVALID, CONFLICT, STORE_ERROR, LIMIT_REACHED, NOT_DUE, ACK_REJECTED
}

fun interface OrionFederationRevocationAckVerifier {
    fun verify(
        rawAck: ByteArray,
        rawEvent: ByteArray,
        event: OrionFederationRevocation,
        expectedResponder: OrionFederatedDevice,
        nowEpochSeconds: Long
    ): OrionFederationRevocationAck?

    /** Called only after the outbox has durably committed the ACK and terminal state. */
    fun onAckPersisted(ack: OrionFederationRevocationAck) {}
}

/**
 * Durable delivery state machine for signed peer-revocation events.
 *
 * The store implementation must encrypt event/ACK bytes at rest. Enqueue is
 * payload-first by contract: a row is not deliverable until the exact canonical
 * signed event has been durably persisted. Retries always reuse those bytes.
 */
class OrionFederationRevocationOutbox(
    private val store: OrionFederationRevocationOutboxStore,
    private val capacity: Int = DEFAULT_CAPACITY
) {
    private val entries = linkedMapOf<String, OrionFederationRevocationOutboxEntry>()

    init {
        require(capacity in 1..MAX_CAPACITY)
        val loaded = store.loadAll()
        require(loaded.size <= capacity && loaded.map { it.eventId }.distinct().size == loaded.size)
        require(loaded.all { it.hasValidPayload() })
        loaded.forEach { entries[it.eventId] = it.detachedCopy() }
    }

    @Synchronized
    fun enqueue(
        rawEvent: ByteArray,
        localIssuer: OrionFederatedDevice,
        expectedResponder: OrionFederatedDevice,
        explicitlyApproved: Boolean,
        nowEpochSeconds: Long
    ): OrionFederationRevocationOutboxResult {
        if (!explicitlyApproved || !localIssuer.isValid() || !expectedResponder.isValid() ||
            rawEvent.isEmpty() || rawEvent.size > OrionFederationRevocationJsonCodec.MAX_BYTES ||
            nowEpochSeconds <= 0) return OrionFederationRevocationOutboxResult.INVALID
        val event = runCatching { OrionFederationRevocationJsonCodec.decode(rawEvent) }
            .getOrNull() ?: return OrionFederationRevocationOutboxResult.INVALID
        if (event.issuer.deviceId != localIssuer.deviceId ||
            event.issuer.signingKeyId != localIssuer.signingKeyId ||
            !event.issuer.signingPublicKey.contentEquals(localIssuer.signingPublicKey) ||
            event.issuer.protocolVersion != localIssuer.protocolVersion ||
            !event.issuer.keyAgreementPublicKey.contentEquals(localIssuer.keyAgreementPublicKey) ||
            event.issuer.deviceId == expectedResponder.deviceId)
            return OrionFederationRevocationOutboxResult.INVALID
        val existing = entries[event.eventId]
        val digest = sha256(rawEvent)
        if (existing != null) return if (existing.eventSha256 == digest &&
            existing.responderDeviceId == expectedResponder.deviceId)
            OrionFederationRevocationOutboxResult.OK else OrionFederationRevocationOutboxResult.CONFLICT
        if (entries.size >= capacity) return OrionFederationRevocationOutboxResult.LIMIT_REACHED
        val entry = OrionFederationRevocationOutboxEntry(
            event.eventId, event.targetDeviceId, event.targetSigningKeyId,
            expectedResponder.deviceId, event.registryVersion, nowEpochSeconds,
            nowEpochSeconds, nowEpochSeconds, 0,
            OrionFederationRevocationDeliveryState.PENDING,
            rawEvent.copyOf(), digest
        )
        if (!entry.hasValidPayload()) return OrionFederationRevocationOutboxResult.INVALID
        if (!runCatching { store.put(entry.detachedCopy()) }.getOrDefault(false))
            return OrionFederationRevocationOutboxResult.STORE_ERROR
        entries[event.eventId] = entry
        return OrionFederationRevocationOutboxResult.OK
    }

    @Synchronized
    fun loadForDelivery(eventId: String, nowEpochSeconds: Long): ByteArray? {
        val entry = entries[eventId] ?: return null
        // This read-only accessor must never expose a payload while a
        // delivery lease is active. Actual delivery must use claimDelivery(),
        // which atomically acquires/reclaims the lease before returning bytes.
        if (entry.state != OrionFederationRevocationDeliveryState.PENDING ||
            nowEpochSeconds < entry.nextAttemptAtEpochSeconds || !entry.hasValidPayload()) return null
        return entry.eventBytes.copyOf()
    }

    /**
     * Atomically claims one delivery attempt. A concurrent caller cannot send an
     * IN_FLIGHT row until its lease expires. Expired leases recover work after a
     * process death; the 90-second lease exceeds the Android transport's 30-second
     * maximum timeout. All callers sharing this outbox instance serialize here.
     */
    @Synchronized
    fun claimDelivery(eventId: String, nowEpochSeconds: Long): OrionFederationRevocationDeliveryClaim? {
        if (nowEpochSeconds <= 0L) return null
        val current = entries[eventId] ?: return null
        if (!current.hasValidPayload() || nowEpochSeconds < current.nextAttemptAtEpochSeconds ||
            nowEpochSeconds < current.updatedAtEpochSeconds) return null
        val claimBase = when (current.state) {
            OrionFederationRevocationDeliveryState.PENDING -> current
            OrionFederationRevocationDeliveryState.IN_FLIGHT -> {
                if (nowEpochSeconds - current.updatedAtEpochSeconds < DELIVERY_LEASE_SECONDS) return null
                // A lease that expires without a persisted outcome represents an
                // abandoned attempt (typically process death). Count it before
                // reclaiming so repeated crashes cannot bypass MAX_ATTEMPTS.
                val abandonedAttempts = current.attempts + 1
                if (abandonedAttempts >= OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS) {
                    val exhausted = current.copy(
                        state = OrionFederationRevocationDeliveryState.EXHAUSTED,
                        attempts = abandonedAttempts,
                        updatedAtEpochSeconds = nowEpochSeconds,
                        nextAttemptAtEpochSeconds = nowEpochSeconds,
                        lastErrorCode = "DELIVERY_LEASE_EXPIRED",
                        leaseId = null
                    )
                    persist(exhausted)
                    return null
                }
                current.copy(
                    attempts = abandonedAttempts,
                    lastErrorCode = "DELIVERY_LEASE_EXPIRED"
                )
            }
            else -> return null
        }
        val claimed = claimBase.copy(
            state = OrionFederationRevocationDeliveryState.IN_FLIGHT,
            updatedAtEpochSeconds = nowEpochSeconds
        )
        val tokenized = claimed.copy(leaseId = UUID.randomUUID().toString())
        if (persist(tokenized) != OrionFederationRevocationOutboxResult.OK) return null
        return OrionFederationRevocationDeliveryClaim(
            tokenized.eventId, tokenized.eventBytes.copyOf(), tokenized.leaseId!!
        )
    }

    /** Compatibility accessor; state-changing outcomes still require the opaque leaseId. */
    @Deprecated("Use claimDelivery() and retain its opaque leaseId.")
    @Synchronized
    fun claimForDelivery(eventId: String, nowEpochSeconds: Long): ByteArray? =
        claimDelivery(eventId, nowEpochSeconds)?.exactEventBytes

    /** Legacy state transition retained for callers that explicitly manage attempts. */
    @Synchronized
    fun markInFlight(eventId: String, nowEpochSeconds: Long): OrionFederationRevocationOutboxResult {
        val current = entries[eventId] ?: return OrionFederationRevocationOutboxResult.NOT_FOUND
        if (current.state != OrionFederationRevocationDeliveryState.PENDING ||
            nowEpochSeconds < current.nextAttemptAtEpochSeconds ||
            nowEpochSeconds < current.updatedAtEpochSeconds) return OrionFederationRevocationOutboxResult.NOT_DUE
        val tokenized = current.copy(state = OrionFederationRevocationDeliveryState.IN_FLIGHT,
            updatedAtEpochSeconds = nowEpochSeconds, leaseId = UUID.randomUUID().toString())
        return persist(tokenized)
    }

    @Synchronized
    fun acceptAck(
        eventId: String,
        rawAck: ByteArray,
        responder: OrionFederatedDevice,
        localDeviceId: String,
        verifier: OrionFederationRevocationAckVerifier,
        nowEpochSeconds: Long,
        expectedLeaseId: String
    ): OrionFederationRevocationOutboxResult {
        val current = entries[eventId] ?: return OrionFederationRevocationOutboxResult.NOT_FOUND
        if (current.state != OrionFederationRevocationDeliveryState.IN_FLIGHT ||
            current.leaseId != expectedLeaseId ||
            responder.deviceId != current.responderDeviceId || !current.hasValidPayload())
            return OrionFederationRevocationOutboxResult.CONFLICT
        if (nowEpochSeconds < current.updatedAtEpochSeconds ||
            rawAck.isEmpty() || rawAck.size > OrionFederationRevocationAckJsonCodec.MAX_BYTES)
            return OrionFederationRevocationOutboxResult.INVALID
        val event = runCatching { OrionFederationRevocationJsonCodec.decode(current.eventBytes) }
            .getOrNull() ?: return OrionFederationRevocationOutboxResult.INVALID
        val ack = runCatching {
            verifier.verify(rawAck.copyOf(), current.eventBytes.copyOf(), event, responder, nowEpochSeconds)
        }.getOrNull()
        if (ack == null) {
            // Preserve the untrusted response for diagnostics and stop automatic
            // resend loops. It is evidence of a protocol/security failure, not an ACK.
            val quarantined = persist(current.copy(
                state = OrionFederationRevocationDeliveryState.REJECTED,
                updatedAtEpochSeconds = nowEpochSeconds,
                ackBytes = rawAck.copyOf(),
                lastErrorCode = "ACK_VERIFICATION_FAILED",
                leaseId = null
            ))
            return if (quarantined == OrionFederationRevocationOutboxResult.OK)
                OrionFederationRevocationOutboxResult.ACK_REJECTED else quarantined
        }
        if (ack.eventId != eventId || event.issuer.deviceId != localDeviceId) {
            // A cryptographically valid ACK can still be bound to the wrong
            // request or local identity. Quarantine it durably instead of
            // leaving the row IN_FLIGHT (which would permit repeated delivery).
            val quarantined = persist(current.copy(
                state = OrionFederationRevocationDeliveryState.REJECTED,
                updatedAtEpochSeconds = nowEpochSeconds,
                ackBytes = rawAck.copyOf(),
                lastErrorCode = "ACK_CONTEXT_MISMATCH",
                leaseId = null
            ))
            return if (quarantined == OrionFederationRevocationOutboxResult.OK)
                OrionFederationRevocationOutboxResult.ACK_REJECTED else quarantined
        }
        if (ack.result !in POSITIVE_RESULTS) {
            val rejectedState = if (ack.result == "STALE_REGISTRY_VERSION")
                OrionFederationRevocationDeliveryState.CONFLICT
            else OrionFederationRevocationDeliveryState.REJECTED
            val saved = persist(current.copy(state = rejectedState,
                updatedAtEpochSeconds = nowEpochSeconds, ackBytes = rawAck.copyOf(),
                lastErrorCode = ack.result, leaseId = null))
            if (saved == OrionFederationRevocationOutboxResult.OK) {
                runCatching { verifier.onAckPersisted(ack) }
                return OrionFederationRevocationOutboxResult.ACK_REJECTED
            }
            return saved
        }
        val saved = persist(current.copy(state = OrionFederationRevocationDeliveryState.ACKNOWLEDGED,
            updatedAtEpochSeconds = nowEpochSeconds, ackBytes = rawAck.copyOf(), leaseId = null))
        if (saved == OrionFederationRevocationOutboxResult.OK) {
            runCatching { verifier.onAckPersisted(ack) }
        }
        return saved
    }

    /**
     * Compute exponential backoff from the current persisted attempt count
     * while holding the outbox monitor. This avoids deriving a delay from a
     * stale coordinator snapshot when multiple workers race to report failure.
     */
    @Synchronized
    fun scheduleRetryWithBackoff(
        eventId: String,
        nowEpochSeconds: Long,
        baseDelaySeconds: Long,
        errorCode: String,
        expectedLeaseId: String
    ): OrionFederationRevocationOutboxResult {
        if (baseDelaySeconds !in 1L..MAX_RETRY_DELAY_SECONDS)
            return OrionFederationRevocationOutboxResult.INVALID
        val current = entries[eventId] ?: return OrionFederationRevocationOutboxResult.NOT_FOUND
        if (nowEpochSeconds <= 0L ||
            baseDelaySeconds !in 1L..MAX_RETRY_DELAY_SECONDS ||
            !errorCode.matches(Regex("[A-Z][A-Z0-9_]{1,63}")))
            return OrionFederationRevocationOutboxResult.INVALID
        if (current.state != OrionFederationRevocationDeliveryState.IN_FLIGHT ||
            current.leaseId != expectedLeaseId)
            return OrionFederationRevocationOutboxResult.CONFLICT
        if (nowEpochSeconds < current.updatedAtEpochSeconds)
            return OrionFederationRevocationOutboxResult.INVALID
        val multiplier = 1L shl current.attempts.coerceIn(0, 20)
        val delay = if (baseDelaySeconds > MAX_RETRY_DELAY_SECONDS / multiplier)
            MAX_RETRY_DELAY_SECONDS
        else minOf(MAX_RETRY_DELAY_SECONDS, baseDelaySeconds * multiplier)
        return scheduleRetry(eventId, nowEpochSeconds, delay, errorCode)
    }

    @Synchronized
    private fun scheduleRetry(
        eventId: String, nowEpochSeconds: Long, delaySeconds: Long, errorCode: String
    ): OrionFederationRevocationOutboxResult {
        val current = entries[eventId] ?: return OrionFederationRevocationOutboxResult.NOT_FOUND
        if (current.state != OrionFederationRevocationDeliveryState.IN_FLIGHT ||
            nowEpochSeconds < current.updatedAtEpochSeconds || delaySeconds !in 1L..MAX_RETRY_DELAY_SECONDS ||
            !errorCode.matches(Regex("[A-Z][A-Z0-9_]{1,63}")))
            return OrionFederationRevocationOutboxResult.INVALID
        val attempts = current.attempts + 1
        val terminal = attempts >= OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS
        val nextAttempt = if (terminal) nowEpochSeconds
            else if (nowEpochSeconds > Long.MAX_VALUE - delaySeconds) Long.MAX_VALUE
            else nowEpochSeconds + delaySeconds
        return persist(current.copy(
            state = if (terminal) OrionFederationRevocationDeliveryState.EXHAUSTED
                else OrionFederationRevocationDeliveryState.PENDING,
            attempts = attempts, updatedAtEpochSeconds = nowEpochSeconds,
            nextAttemptAtEpochSeconds = nextAttempt,
            lastErrorCode = errorCode,
            leaseId = null
        ))
    }

    /** Remove only after the caller has durably archived the signed ACK evidence. */
    @Synchronized
    fun removeAcknowledged(eventId: String): OrionFederationRevocationOutboxResult {
        val current = entries[eventId] ?: return OrionFederationRevocationOutboxResult.NOT_FOUND
        if (current.state != OrionFederationRevocationDeliveryState.ACKNOWLEDGED ||
            current.ackBytes == null) return OrionFederationRevocationOutboxResult.CONFLICT
        // Archive first. If the process dies after archive commit but before
        // outbox deletion, the duplicate is harmless and the next cleanup is idempotent.
        if (!runCatching { store.archiveAcknowledged(current.detachedCopy()) }.getOrDefault(false))
            return OrionFederationRevocationOutboxResult.STORE_ERROR
        if (!runCatching { store.hasArchivedAcknowledgement(current.detachedCopy()) }.getOrDefault(false))
            return OrionFederationRevocationOutboxResult.STORE_ERROR
        if (!runCatching { store.remove(eventId) }.getOrDefault(false))
            return OrionFederationRevocationOutboxResult.STORE_ERROR
        entries.remove(eventId)
        return OrionFederationRevocationOutboxResult.OK
    }

    @Synchronized
    fun snapshot(): List<OrionFederationRevocationOutboxEntry> =
        entries.values.map { it.detachedCopy() }.sortedBy { it.createdAtEpochSeconds }

    private fun persist(entry: OrionFederationRevocationOutboxEntry): OrionFederationRevocationOutboxResult {
        if (!entry.hasValidPayload()) return OrionFederationRevocationOutboxResult.INVALID
        val previous = entries[entry.eventId]
        if (previous != null && !allowedTransition(previous, entry))
            return OrionFederationRevocationOutboxResult.CONFLICT
        if (previous == null) return OrionFederationRevocationOutboxResult.NOT_FOUND
        if (!runCatching { store.put(entry.detachedCopy()) }.getOrDefault(false))
            return OrionFederationRevocationOutboxResult.STORE_ERROR
        entries[entry.eventId] = entry.detachedCopy()
        return OrionFederationRevocationOutboxResult.OK
    }

    /**
     * Enforce the state machine above every storage adapter. A custom or
     * in-memory store must not be able to bypass the same transition rules
     * that the Android encrypted store enforces at its persistence boundary.
     */
    private fun allowedTransition(
        old: OrionFederationRevocationOutboxEntry,
        new: OrionFederationRevocationOutboxEntry
    ): Boolean {
        if (!sameEvent(old, new) || new.updatedAtEpochSeconds < old.updatedAtEpochSeconds)
            return false
        if (old.state == new.state) {
            if (old.state != OrionFederationRevocationDeliveryState.IN_FLIGHT) {
                return old.updatedAtEpochSeconds == new.updatedAtEpochSeconds &&
                    old.nextAttemptAtEpochSeconds == new.nextAttemptAtEpochSeconds &&
                    old.attempts == new.attempts && old.lastErrorCode == new.lastErrorCode &&
                    nullableBytesEqual(old.ackBytes, new.ackBytes)
            }
            return new.updatedAtEpochSeconds > old.updatedAtEpochSeconds &&
                new.leaseId != old.leaseId &&
                new.attempts == old.attempts + 1 &&
                new.lastErrorCode == "DELIVERY_LEASE_EXPIRED" &&
                new.nextAttemptAtEpochSeconds == old.nextAttemptAtEpochSeconds &&
                old.ackBytes == null && new.ackBytes == null
        }
        return when (old.state) {
            OrionFederationRevocationDeliveryState.PENDING ->
                new.state == OrionFederationRevocationDeliveryState.IN_FLIGHT &&
                    new.attempts == old.attempts &&
                    new.nextAttemptAtEpochSeconds == old.nextAttemptAtEpochSeconds &&
                    new.lastErrorCode == old.lastErrorCode && new.ackBytes == null
            OrionFederationRevocationDeliveryState.IN_FLIGHT -> when (new.state) {
                OrionFederationRevocationDeliveryState.PENDING ->
                    new.attempts == old.attempts + 1 &&
                        new.nextAttemptAtEpochSeconds >= new.updatedAtEpochSeconds &&
                        new.lastErrorCode != null && new.ackBytes == null
                OrionFederationRevocationDeliveryState.ACKNOWLEDGED,
                OrionFederationRevocationDeliveryState.REJECTED,
                OrionFederationRevocationDeliveryState.CONFLICT ->
                    new.attempts == old.attempts &&
                        new.nextAttemptAtEpochSeconds == old.nextAttemptAtEpochSeconds &&
                        new.ackBytes != null
                OrionFederationRevocationDeliveryState.EXHAUSTED ->
                    new.attempts == OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS &&
                        new.nextAttemptAtEpochSeconds == new.updatedAtEpochSeconds &&
                        new.lastErrorCode != null && new.ackBytes == null
                else -> false
            }
            OrionFederationRevocationDeliveryState.ACKNOWLEDGED,
            OrionFederationRevocationDeliveryState.REJECTED,
            OrionFederationRevocationDeliveryState.CONFLICT,
            OrionFederationRevocationDeliveryState.EXHAUSTED -> false
        }
    }

    private fun sameEvent(
        old: OrionFederationRevocationOutboxEntry,
        new: OrionFederationRevocationOutboxEntry
    ): Boolean = old.eventId == new.eventId &&
        old.targetDeviceId == new.targetDeviceId &&
        old.targetSigningKeyId == new.targetSigningKeyId &&
        old.responderDeviceId == new.responderDeviceId &&
        old.registryVersion == new.registryVersion &&
        old.createdAtEpochSeconds == new.createdAtEpochSeconds &&
        old.eventSha256 == new.eventSha256 &&
        old.eventBytes.contentEquals(new.eventBytes)

    private fun nullableBytesEqual(left: ByteArray?, right: ByteArray?): Boolean =
        if (left == null || right == null) left == null && right == null
        else left.contentEquals(right)

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        const val DELIVERY_LEASE_SECONDS = 90L
        const val DEFAULT_CAPACITY = 128
        const val MAX_CAPACITY = 1024
        const val MAX_RETRY_DELAY_SECONDS = 7L * 24 * 60 * 60
        val POSITIVE_RESULTS = setOf("APPLIED", "ALREADY_APPLIED")
    }
}
