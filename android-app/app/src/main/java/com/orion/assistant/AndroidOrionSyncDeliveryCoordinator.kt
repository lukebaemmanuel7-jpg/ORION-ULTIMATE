package com.orion.assistant

import com.orion.assistant.core.AndroidOrionFederationIdentityService
import com.orion.assistant.core.OrionFederatedDevice
import com.orion.assistant.core.OrionSyncJournalResult
import com.orion.assistant.core.OrionSyncPeerTransport
import com.orion.assistant.core.OrionSyncWireCipher

/**
 * First Android delivery coordinator for the durable ORION outbox.
 *
 * This is a blocking worker component: invoke from WorkManager or another
 * background executor, never from the UI thread. The injected transport must
 * provide HTTPS hostname verification and the application's configured TLS
 * trust/client-certificate policy. HTTP success alone is never accepted.
 */
class AndroidOrionSyncDeliveryCoordinator(
    private val identities: AndroidOrionFederationIdentityService,
    private val transport: OrionSyncPeerTransport
) {
    private val outbox = identities.syncOutbox()
    private val ackVerifier = identities.syncAckVerifier()

    enum class Result {
        ACKNOWLEDGED,
        RETRY_SCHEDULED,
        RETRY_NOT_DUE,
        RETRY_EXHAUSTED,
        AUTHORIZATION_DENIED,
        INVALID_ACK,
        OUTBOX_ERROR,
        IDENTITY_NOT_INITIALIZED,
        PEER_MISMATCH
    }

    /**
     * Sends the exact previously persisted envelope and validates the signed ACK.
     * A network failure schedules a bounded retry; an invalid ACK is not retried
     * automatically and leaves the immutable outbox row available for inspection.
     */
    fun deliver(
        entryId: String,
        expectedPeer: OrionFederatedDevice,
        endpoint: String
    ): Result {
        val now = System.currentTimeMillis() / 1000L

        // Recover a crash after ACKNOWLEDGED was committed but before cleanup.
        val finalized = runCatching { outbox.finalizeAcknowledged(entryId) }
            .getOrElse { return Result.OUTBOX_ERROR }
        finalized?.let {
            return if (it == OrionSyncJournalResult.OK) Result.ACKNOWLEDGED else Result.OUTBOX_ERROR
        }

        val localIdentity = runCatching { identities.existingIdentity() }
            .getOrElse { return Result.OUTBOX_ERROR } ?: return Result.IDENTITY_NOT_INITIALIZED
        val localDeviceId = localIdentity.deviceId
        if (!expectedPeer.isValid() || !outbox.isQueuedForPeer(entryId, expectedPeer.deviceId)) {
            return Result.PEER_MISMATCH
        }
        val payload = runCatching { outbox.loadForDelivery(entryId) }.getOrNull()
            ?: return Result.OUTBOX_ERROR
        val expectation = runCatching { outbox.expectationForDelivery(entryId) }.getOrNull()
            ?: return Result.OUTBOX_ERROR

        if (!identities.isPeerAuthorizedForSync(
                expectedPeer, SYNC_READ_PERMISSION, payload.domain
            )) return Result.AUTHORIZATION_DENIED

        if (outbox.stateOf(entryId) == com.orion.assistant.core.OrionSyncJournalState.PENDING &&
            (outbox.nextAttemptAt(entryId) ?: 0L) > now) return Result.RETRY_NOT_DUE
        val prepared = runCatching { outbox.prepareForDelivery(entryId, now) }
            .getOrElse { OrionSyncJournalResult.STORE_ERROR }
        if (prepared != OrionSyncJournalResult.OK) return Result.OUTBOX_ERROR

        // Consent may have been revoked while the row was being prepared.
        if (!identities.isPeerAuthorizedForSync(
                expectedPeer, SYNC_READ_PERMISSION, payload.domain
            )) return deferAuthorization(entryId)

        val encryptedAck = try {
            identities.withPeerAuthorizationForSync(
                expectedPeer, SYNC_READ_PERMISSION, payload.domain
            ) {
                transport.exchange(endpoint, payload.envelope.copyOf())
            } ?: return deferAuthorization(entryId)
        } catch (_: Exception) {
            val retry = outbox.scheduleRetry(
                entryId, System.currentTimeMillis() / 1000L,
                NETWORK_RETRY_SECONDS, NETWORK_ERROR_CODE
            )
            if (retry != OrionSyncJournalResult.OK) return Result.OUTBOX_ERROR
            return when (outbox.stateOf(entryId)) {
                com.orion.assistant.core.OrionSyncJournalState.PENDING -> Result.RETRY_SCHEDULED
                com.orion.assistant.core.OrionSyncJournalState.FAILED -> Result.RETRY_EXHAUSTED
                else -> Result.OUTBOX_ERROR
            }
        }

        val signedAck = try {
            val ackCipher = OrionSyncWireCipher(
                activeKeyVersion = { ACTIVE_KEY_VERSION },
                keyResolver = { keyPeerId, version, sender, recipient ->
                    require(keyPeerId == expectedPeer.deviceId &&
                        sender == expectedPeer.deviceId && recipient == localDeviceId)
                    identities.deriveSyncKey(
                        localIdentity, expectedPeer, sender, recipient, version
                    )
                }
            )
            ackCipher.decrypt(
                envelope = encryptedAck,
                expectedSenderDeviceId = expectedPeer.deviceId,
                expectedRecipientDeviceId = localDeviceId,
                expectedSessionId = expectation.sessionId,
                expectedSequence = expectation.sequence
            )
        } catch (_: Exception) {
            return Result.INVALID_ACK
        }

        if (!identities.isPeerAuthorizedForSync(
                expectedPeer, SYNC_READ_PERMISSION, payload.domain
            )) return deferAuthorization(entryId)

        val acknowledged = runCatching {
            outbox.verifyAndAcknowledge(
                rawAck = signedAck,
                expectedPeer = expectedPeer,
                localDeviceId = localDeviceId,
                expectation = expectation,
                verifier = ackVerifier,
                nowEpochSeconds = System.currentTimeMillis() / 1000L
            )
        }.getOrElse { return Result.OUTBOX_ERROR }
        return when (acknowledged) {
            OrionSyncJournalResult.OK -> Result.ACKNOWLEDGED
            OrionSyncJournalResult.CONFLICT, OrionSyncJournalResult.INVALID ->
                Result.INVALID_ACK
            else -> Result.OUTBOX_ERROR
        }
    }

    private fun deferAuthorization(entryId: String): Result {
        val now = System.currentTimeMillis() / 1000L
        val scheduled = outbox.scheduleRetry(
            entryId, now, NETWORK_RETRY_SECONDS, AUTHORIZATION_REVOKED_CODE
        )
        return if (scheduled == OrionSyncJournalResult.OK) {
            Result.AUTHORIZATION_DENIED
        } else {
            Result.OUTBOX_ERROR
        }
    }

    companion object {
        private const val SYNC_READ_PERMISSION = "sync:read"
        private const val ACTIVE_KEY_VERSION = 1
        private const val NETWORK_RETRY_SECONDS = 60L
        private const val NETWORK_ERROR_CODE = "NETWORK_ERROR"
        private const val AUTHORIZATION_REVOKED_CODE = "AUTHORIZATION_REVOKED"
    }
}
