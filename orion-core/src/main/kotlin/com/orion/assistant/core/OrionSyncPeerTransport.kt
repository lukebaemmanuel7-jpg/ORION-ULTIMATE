package com.orion.assistant.core

/**
 * Platform-neutral byte transport for one already-authenticated ORION sync envelope.
 *
 * Implementations must use authenticated HTTPS, bound both directions, reject
 * redirects, and return opaque response bytes. Callers remain responsible for
 * AEAD/WIRE verification, ACK signature/binding checks, replay protection,
 * consent, and durable journal transitions.
 */
fun interface OrionSyncPeerTransport {
    /** Blocking network operation. Call only from a background executor/dispatcher. */
    fun exchange(endpoint: String, encryptedEnvelope: ByteArray): ByteArray
}
