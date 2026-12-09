package com.orion.assistant.core

import java.security.MessageDigest

/**
 * Immutable payload persistence for the sync outbox.
 *
 * The exact already-signed/encrypted envelope is retained across process death.
 * Implementations must be durable, confidential at rest, and fail closed on
 * identifier/digest mismatch. A retry MUST load these bytes rather than rebuild
 * or re-sign the envelope.
 */
data class OrionSyncOutboxPayload(
    val entryId: String,
    /** SHA-256 of the BATCH payload acknowledged by the remote peer. */
    val batchDigest: String,
    /** SHA-256 of the exact persisted signed/encrypted envelope bytes. */
    val envelopeSha256: String,
    val sessionId: String,
    val sequence: Long,
    val domain: String,
    val envelope: ByteArray
) {
    fun hasValidDigest(): Boolean =
        batchDigest.matches(Regex("[a-f0-9]{64}")) &&
            envelopeSha256.matches(Regex("[a-f0-9]{64}")) &&
            sessionId.matches(Regex("[A-Za-z0-9-]{16,64}")) &&
            sequence >= 0L && domain in setOf("KNOWLEDGE", "DOCUMENT", "TASK") &&
            envelope.isNotEmpty() && envelope.size <= 6 * 1024 * 1024 &&
            MessageDigest.getInstance("SHA-256").digest(envelope)
                .joinToString("") { "%02x".format(it) } == envelopeSha256

    fun detachedCopy(): OrionSyncOutboxPayload =
        copy(envelope = envelope.copyOf())
}

interface OrionSyncOutboxPayloadStore {
    /** Insert once. Repeating identical bytes is idempotent; different bytes conflict. */
    fun put(payload: OrionSyncOutboxPayload): Boolean

    /** Returns a detached copy after decrypting and verifying its digest. */
    fun get(entryId: String): OrionSyncOutboxPayload?

    /** Delete only after the corresponding journal entry is durably ACKNOWLEDGED. */
    fun remove(entryId: String): Boolean

    fun listIds(): Set<String>
}
