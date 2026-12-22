package com.orion.assistant.core

import android.content.Context
import java.security.MessageDigest

/**
 * Android ACK verifier. It is deliberately separate from the HTTP transport:
 * a successful HTTP response is untrusted until this class accepts the signed
 * ACK against the immutable outbox context.
 */
class AndroidOrionSyncAckVerifier(
    context: Context,
    private val identities: AndroidOrionFederationIdentityService
) : OrionSyncAckVerifier {
    private val replay = AndroidKeystoreAuthenticatedReplayStore(context.applicationContext)
    private val peerReplayIndex = AndroidKeystorePeerReplayIndex(context.applicationContext)

    /** Purge every known replay session for a revoked peer, including ACKed batches. */
    fun invalidatePeer(peerDeviceId: String, additionalSessions: Set<String> = emptySet()): Boolean {
        val indexed = peerReplayIndex.sessionsFor(peerDeviceId) ?: return false
        val allSessions = indexed + additionalSessions
        if (!replay.invalidateSessions(allSessions)) return false
        return peerReplayIndex.forget(peerDeviceId)
    }

    override fun verify(
        rawAck: ByteArray,
        expectedPeer: OrionFederatedDevice,
        localDeviceId: String,
        expectation: OrionSyncAckExpectation
    ): Boolean = identities.withPeerAuthorizationForSync(
        expectedPeer, SYNC_READ_PERMISSION, expectation.domain
    ) {
        runCatching {
            require(rawAck.isNotEmpty() && rawAck.size <= OrionSyncV1JsonCodec.MAX_ACK_BYTES)
            require(expectedPeer.isValid() && localDeviceId.matches(DEVICE_ID))
            require(expectedPeer.deviceId != localDeviceId && expectation.isValid())

            // Revalidate the exact pinned identity and current consent at ACK time.
            require(identities.isPeerAuthorizedForSync(
                expectedPeer, SYNC_READ_PERMISSION, expectation.domain
            )) { "Peer is no longer trusted or authorized for this sync domain." }

            val ack = OrionSyncV1JsonCodec.decodeAck(
                rawAck,
                expectedSender = expectedPeer.deviceId,
                expectedRecipient = localDeviceId
            )
            require(ack.senderKeyId == expectedPeer.signingKeyId)
            require(ack.sessionId == expectation.sessionId)
            require(ack.sequence == expectation.sequence)
            require(ack.batchId == expectation.batchId)
            require(ack.batchDigest == expectation.batchDigest)

            val unsignedTranscript = OrionSyncV1JsonCodec.ackSigningPayload(ack)
            require(identities.signatureVerifier().verify(
                expectedPeer, unsignedTranscript, ack.signature
            )) { "ACK signature invalid or non-canonical." }

            // Commit replay state only after identity, authorization, binding and
            // signature checks. An identical retransmission is idempotent.
            val fingerprint = MessageDigest.getInstance("SHA-256").digest(rawAck)
                .joinToString("") { "%02x".format(it) }
            require(replay.acceptAuthenticated(ack.sessionId, ack.sequence, fingerprint)) {
                "ACK replayed with a different fingerprint or outside the sequence window."
            }
            require(peerReplayIndex.record(expectedPeer.deviceId, ack.sessionId)) {
                "Could not persist ACK session ownership for the authenticated peer."
            }
            true
        }.getOrDefault(false)
    } ?: false

    companion object {
        private const val SYNC_READ_PERMISSION = "sync:read"
        private val DEVICE_ID = Regex("[A-Za-z0-9._-]{8,80}")
    }
}
