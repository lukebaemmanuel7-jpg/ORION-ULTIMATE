package com.orion.assistant.core

/** Immutable outbound transfer context against which an ACK must be checked. */
data class OrionSyncAckExpectation(
    val sessionId: String,
    val sequence: Long,
    val batchId: String,
    val batchDigest: String,
    val domain: String
) {
    fun isValid(): Boolean =
        sessionId.matches(Regex("[A-Za-z0-9-]{16,64}")) &&
            sequence >= 0L &&
            batchId.matches(Regex("batch-[a-f0-9]{32}")) &&
            batchDigest.matches(Regex("[a-f0-9]{64}")) &&
            domain in setOf("KNOWLEDGE", "DOCUMENT", "TASK")
}

/**
 * Authenticates an ACK against the exact persisted outbox context.
 * Implementations must check the pinned peer, scoped permission, signature,
 * all transfer bindings, and durable replay protection before returning true.
 */
fun interface OrionSyncAckVerifier {
    fun verify(
        rawAck: ByteArray,
        expectedPeer: OrionFederatedDevice,
        localDeviceId: String,
        expectation: OrionSyncAckExpectation
    ): Boolean
}
