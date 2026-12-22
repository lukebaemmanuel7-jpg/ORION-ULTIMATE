package com.orion.assistant.core

/**
 * Durable replay fence for authenticated acknowledgements.
 *
 * A fresh sequence is committed before true is returned. An exact retransmission
 * with the same session, sequence and SHA-256 fingerprint is idempotently accepted
 * so a lost local journal commit can recover; a different fingerprint at the same
 * sequence is always rejected.
 */
fun interface OrionAuthenticatedReplayStore {
    fun acceptAuthenticated(sessionId: String, sequence: Long, fingerprintSha256: String): Boolean
}
