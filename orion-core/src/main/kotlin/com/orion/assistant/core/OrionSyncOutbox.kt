package com.orion.assistant.core

/**
 * Coordinates the two durable outbox stores without pretending they share a
 * transaction. Payload-first enqueue and ACK-first cleanup make crashes recoverable:
 * a failed journal write leaves a discoverable orphan payload; a failed cleanup
 * leaves an ACKNOWLEDGED journal row and can be retried safely.
 *
 * Callers MUST authenticate and verify a peer ACK before invoking
 * acknowledgeVerified(). This class does not perform network or cryptographic work.
 */
class OrionSyncOutbox(
    private val journal: OrionSyncJournal,
    private val payloads: OrionSyncOutboxPayloadStore
) {
    @Synchronized
    fun enqueue(
        entry: OrionSyncJournalEntry,
        envelope: ByteArray,
        expectation: OrionSyncAckExpectation
    ): OrionSyncJournalResult {
        val immutableEnvelope = envelope.copyOf()
        if (entry.state != OrionSyncJournalState.PENDING || entry.attempts != 0 ||
            !entry.batchDigest.matches(Regex("[a-f0-9]{64}")) ||
            !expectation.isValid() || expectation.batchId != entry.id ||
            expectation.batchDigest != entry.batchDigest) return OrionSyncJournalResult.INVALID
        val payload = OrionSyncOutboxPayload(
            entry.id, entry.batchDigest, sha256(immutableEnvelope),
            expectation.sessionId, expectation.sequence, expectation.domain, immutableEnvelope
        )
        if (!payload.hasValidDigest() || !payloads.put(payload)) return OrionSyncJournalResult.STORE_ERROR
        // Payload is durable before metadata becomes visible to the delivery worker.
        return journal.enqueue(entry)
    }

    /** Returns the exact persisted bytes; never regenerates or re-signs a retry. */
    @Synchronized
    fun loadForDelivery(entryId: String): OrionSyncOutboxPayload? {
        val entry = journal.snapshot().singleOrNull { it.id == entryId } ?: return null
        if (entry.state != OrionSyncJournalState.PENDING &&
            entry.state != OrionSyncJournalState.IN_FLIGHT) return null
        val payload = payloads.get(entryId) ?: return null
        require(payload.batchDigest == entry.batchDigest && payload.hasValidDigest()) {
            "Persisted sync envelope differs from its journal digest"
        }
        return payload
    }

    @Synchronized
    fun stateOf(entryId: String): OrionSyncJournalState? =
        journal.snapshot().singleOrNull { it.id == entryId }?.state

    @Synchronized
    fun nextAttemptAt(entryId: String): Long? =
        journal.snapshot().singleOrNull { it.id == entryId }?.nextAttemptAtEpochSeconds

    @Synchronized
    fun isQueuedForPeer(entryId: String, peerDeviceId: String): Boolean =
        journal.snapshot().singleOrNull { it.id == entryId }?.peerDeviceId == peerDeviceId

    /** Complete cleanup after a previously durable ACK without resending the transfer. */
    @Synchronized
    fun finalizeAcknowledged(entryId: String): OrionSyncJournalResult? {
        val entry = journal.snapshot().singleOrNull { it.id == entryId } ?: return null
        if (entry.state != OrionSyncJournalState.ACKNOWLEDGED) return null
        if (payloads.get(entryId) != null && !payloads.remove(entryId)) {
            return OrionSyncJournalResult.STORE_ERROR
        }
        return journal.removeAcknowledged(entryId)
    }

    /** Reconstruct the exact ACK expectation from encrypted persisted metadata. */
    @Synchronized
    fun expectationForDelivery(entryId: String): OrionSyncAckExpectation? {
        val payload = loadForDelivery(entryId) ?: return null
        return OrionSyncAckExpectation(
            sessionId = payload.sessionId,
            sequence = payload.sequence,
            batchId = payload.entryId,
            batchDigest = payload.batchDigest,
            domain = payload.domain
        ).takeIf { it.isValid() }
    }

    /** Start a pending delivery or resume the same already in-flight immutable envelope. */
    @Synchronized
    fun prepareForDelivery(entryId: String, nowEpochSeconds: Long): OrionSyncJournalResult {
        val entry = journal.snapshot().singleOrNull { it.id == entryId }
            ?: return OrionSyncJournalResult.NOT_FOUND
        if (loadForDelivery(entryId) == null) return OrionSyncJournalResult.STORE_ERROR
        return when (entry.state) {
            OrionSyncJournalState.PENDING -> journal.markInFlight(entryId, nowEpochSeconds)
            OrionSyncJournalState.IN_FLIGHT -> OrionSyncJournalResult.OK
            else -> OrionSyncJournalResult.CONFLICT
        }
    }

    @Synchronized
    fun scheduleRetry(
        entryId: String,
        nowEpochSeconds: Long,
        delaySeconds: Long,
        errorCode: String
    ): OrionSyncJournalResult {
        if (delaySeconds !in 1L..OrionSyncJournal.MAX_RETRY_DELAY_SECONDS) {
            return OrionSyncJournalResult.INVALID
        }
        return journal.scheduleRetry(
            entryId, nowEpochSeconds, nowEpochSeconds + delaySeconds, errorCode
        )
    }

    @Synchronized
    fun markInFlight(entryId: String, nowEpochSeconds: Long): OrionSyncJournalResult {
        // Never transition metadata to IN_FLIGHT if the exact envelope is missing.
        if (loadForDelivery(entryId) == null) return OrionSyncJournalResult.STORE_ERROR
        return journal.markInFlight(entryId, nowEpochSeconds)
    }

    /** Verify a signed ACK against the live outbox row before changing durable state. */
    @Synchronized
    fun verifyAndAcknowledge(
        rawAck: ByteArray,
        expectedPeer: OrionFederatedDevice,
        localDeviceId: String,
        expectation: OrionSyncAckExpectation,
        verifier: OrionSyncAckVerifier,
        nowEpochSeconds: Long
    ): OrionSyncJournalResult {
        if (!expectation.isValid() || !expectedPeer.isValid()) {
            return OrionSyncJournalResult.INVALID
        }
        val entry = journal.snapshot().singleOrNull { it.id == expectation.batchId }
            ?: return OrionSyncJournalResult.NOT_FOUND
        if (entry.peerDeviceId != expectedPeer.deviceId ||
            entry.batchDigest != expectation.batchDigest) return OrionSyncJournalResult.CONFLICT
        if (entry.state == OrionSyncJournalState.ACKNOWLEDGED) {
            // Recovery path: the verified ACK was committed before a crash during cleanup.
            if (payloads.get(entry.id) != null && !payloads.remove(entry.id)) {
                return OrionSyncJournalResult.STORE_ERROR
            }
            return journal.removeAcknowledged(entry.id)
        }
        if (entry.state != OrionSyncJournalState.IN_FLIGHT) return OrionSyncJournalResult.CONFLICT
        val storedPayload = loadForDelivery(entry.id) ?: return OrionSyncJournalResult.CONFLICT
        if (storedPayload.sessionId != expectation.sessionId ||
            storedPayload.sequence != expectation.sequence ||
            storedPayload.domain != expectation.domain) return OrionSyncJournalResult.CONFLICT
        val accepted = runCatching {
            verifier.verify(rawAck, expectedPeer, localDeviceId, expectation)
        }.getOrDefault(false)
        if (!accepted) return OrionSyncJournalResult.CONFLICT
        return acknowledgeVerified(
            entry.id, expectedPeer.deviceId, expectation.batchDigest, nowEpochSeconds
        )
    }

    /**
     * Must be called only after signature, peer/session/sequence/batch/digest
     * binding, authorization, and replay checks have all succeeded.
     */
    @Synchronized
    internal fun acknowledgeVerified(
        entryId: String,
        peerDeviceId: String,
        batchDigest: String,
        nowEpochSeconds: Long
    ): OrionSyncJournalResult {
        val result = journal.acknowledge(entryId, peerDeviceId, batchDigest, nowEpochSeconds)
        if (result != OrionSyncJournalResult.OK) return result
        // ACK state is durable before payload deletion. Journal row is removed last.
        if (!payloads.remove(entryId)) return OrionSyncJournalResult.STORE_ERROR
        return journal.removeAcknowledged(entryId)
    }

    /**
     * Purge every queued transfer for a revoked peer. The encrypted payload is
     * deleted before its journal row. If a crash/error occurs between the two,
     * the leftover row cannot be delivered because loadForDelivery() requires
     * the payload. This is cleanup, not the authorization boundary.
     */
    @Synchronized
    fun purgeRevokedPeer(peerDeviceId: String): OrionSyncRevocationCleanupResult {
        if (!peerDeviceId.matches(Regex("[A-Za-z0-9._-]{8,80}"))) {
            return OrionSyncRevocationCleanupResult(
                OrionSyncJournalResult.INVALID, emptySet(), 0
            )
        }
        val entries = journal.snapshot().filter { it.peerDeviceId == peerDeviceId }
        val sessions = linkedSetOf<String>()
        var removed = 0
        for (entry in entries) {
            val stored = runCatching { payloads.get(entry.id) }.getOrNull()
            stored?.sessionId?.let(sessions::add)
            if (!runCatching { payloads.remove(entry.id) }.getOrDefault(false)) {
                return OrionSyncRevocationCleanupResult(
                    OrionSyncJournalResult.STORE_ERROR, sessions, removed
                )
            }
            val journalResult = journal.removeRevokedEntry(entry.id, peerDeviceId)
            if (journalResult != OrionSyncJournalResult.OK &&
                journalResult != OrionSyncJournalResult.NOT_FOUND) {
                return OrionSyncRevocationCleanupResult(journalResult, sessions, removed)
            }
            removed++
        }
        // Session IDs are globally keyed in the replay ledger. Do not erase a
        // session still referenced by another peer's queued outbox entry.
        val stillReferenced = linkedSetOf<String>()
        for (remaining in journal.snapshot()) {
            val remainingPayload = try {
                payloads.get(remaining.id)
            } catch (_: Exception) {
                return OrionSyncRevocationCleanupResult(
                    OrionSyncJournalResult.STORE_ERROR, sessions, removed
                )
            }
            remainingPayload?.sessionId?.let(stillReferenced::add)
        }
        sessions.removeAll(stillReferenced)
        return OrionSyncRevocationCleanupResult(OrionSyncJournalResult.OK, sessions, removed)
    }

    /** Orphans are reported, never auto-deleted: they may represent a crash before journal commit. */
    @Synchronized
    fun orphanPayloadIds(): Set<String> {
        val journalIds = journal.snapshot().map { it.id }.toSet()
        return payloads.listIds() - journalIds
    }

    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}

/** Result of best-effort durable cleanup after the trust tombstone has committed. */
data class OrionSyncRevocationCleanupResult(
    val result: OrionSyncJournalResult,
    val invalidatedSessionIds: Set<String>,
    val removedEntries: Int
)
