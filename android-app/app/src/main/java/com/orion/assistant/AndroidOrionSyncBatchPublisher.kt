package com.orion.assistant

import com.orion.assistant.core.AndroidOrionFederationIdentityService
import com.orion.assistant.core.OrionFederatedDevice
import com.orion.assistant.core.OrionSyncAckExpectation
import com.orion.assistant.core.OrionSyncJournalEntry
import com.orion.assistant.core.OrionSyncJournalResult
import com.orion.assistant.core.OrionSyncJournalState
import com.orion.assistant.core.OrionSyncV1JsonCodec
import com.orion.assistant.core.OrionSyncWireCipher
import com.orion.assistant.core.OrionHeavyTaskCoordinator
import java.security.MessageDigest
import java.util.UUID

/**
 * Creates one homogeneous-domain signed + AEAD-protected batch and persists it
 * in the durable outbox before it becomes eligible for delivery.
 *
 * The caller supplies already-authorized portable records and a unique session
 * sequence. Key version 1 is explicit until the federation key-rotation policy
 * is completed. No network request is made here.
 */
class AndroidOrionSyncBatchPublisher(
    private val identities: AndroidOrionFederationIdentityService
) {
    data class PreparedBatch(
        val batchId: String,
        val batchDigest: String,
        val journalResult: OrionSyncJournalResult
    )

    fun prepareAndQueue(
        localIdentity: OrionFederatedDevice,
        peerIdentity: OrionFederatedDevice,
        records: List<OrionSyncV1JsonCodec.BatchRecord>,
        batchIndex: Int,
        sessionId: String = "session-" + UUID.randomUUID().toString().replace("-", ""),
        sequence: Long = 0L,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L
    ): PreparedBatch? = runCatching {
        OrionHeavyTaskCoordinator().execute("sync.prepare") {
        require(localIdentity.isValid() && localIdentity.protocolVersion == 2)
        require(peerIdentity.isValid() && peerIdentity.protocolVersion == 2)
        require(localIdentity.deviceId != peerIdentity.deviceId)
        require(identities.existingDeviceId() == localIdentity.deviceId) {
            "Local ORION identity is not the provisioned installation identity."
        }
        require(records.size in 1..64 && batchIndex in 0..1_000_000)
        require(sessionId.matches(SESSION) && sequence >= 0L && nowEpochSeconds > 0L)

        val domains = records.map { it.domain }.toSet()
        require(domains.size == 1 && domains.single() in SYNCABLE_DOMAINS) {
            "Each v1 batch must contain records from exactly one authorized domain."
        }
        val domain = domains.single()
        require(identities.isPeerAuthorizedForSync(peerIdentity, SYNC_READ, domain)) {
            "Peer is not currently authorized to receive this domain."
        }

        val batchId = "batch-" + UUID.randomUUID().toString().replace("-", "")
        val batchBytes = OrionSyncV1JsonCodec.encodeBatch(
            batchId, peerIdentity.deviceId, batchIndex.toLong(), records
        )
        val batchDigest = sha256(batchBytes)
        val unsignedWire = OrionSyncV1JsonCodec.wireSigningPayload(
            localIdentity.deviceId,
            localIdentity.signingKeyId,
            peerIdentity.deviceId,
            sessionId,
            sequence,
            batchBytes
        )
        val signature = identities.signer(localIdentity)(unsignedWire)
        val wire = OrionSyncV1JsonCodec.encodeWire(
            localIdentity.deviceId,
            localIdentity.signingKeyId,
            peerIdentity.deviceId,
            sessionId,
            sequence,
            batchBytes,
            signature
        )

        val cipher = OrionSyncWireCipher(
            activeKeyVersion = { 1 },
            keyResolver = { keyPeerId, version, sender, recipient ->
                require(keyPeerId == recipient && version == ACTIVE_KEY_VERSION)
                identities.deriveSyncKey(
                    localIdentity, peerIdentity, sender, recipient, version
                )
            }
        )
        val envelope = cipher.encrypt(
            plaintext = wire,
            senderDeviceId = localIdentity.deviceId,
            recipientDeviceId = peerIdentity.deviceId,
            sessionId = sessionId,
            sequence = sequence
        )
        val expectation = OrionSyncAckExpectation(
            sessionId = sessionId,
            sequence = sequence,
            batchId = batchId,
            batchDigest = batchDigest,
            domain = domain
        )
        val entry = OrionSyncJournalEntry(
            id = batchId,
            peerDeviceId = peerIdentity.deviceId,
            batchIndex = batchIndex,
            batchDigest = batchDigest,
            itemIds = records.map { it.id }.sorted(),
            state = OrionSyncJournalState.PENDING,
            attempts = 0,
            createdAtEpochSeconds = nowEpochSeconds,
            updatedAtEpochSeconds = nowEpochSeconds,
            nextAttemptAtEpochSeconds = nowEpochSeconds
        )
        require(identities.isPeerAuthorizedForSync(peerIdentity, SYNC_READ, domain)) {
            "Peer authorization changed while preparing the batch."
        }
        val result = identities.syncOutbox().enqueue(entry, envelope, expectation)
        PreparedBatch(batchId, batchDigest, result)
        }
    }.getOrNull()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val ACTIVE_KEY_VERSION = 1
        private const val SYNC_READ = "sync:read"
        private val SESSION = Regex("[A-Za-z0-9-]{16,64}")
        private val SYNCABLE_DOMAINS = setOf("KNOWLEDGE", "DOCUMENT", "TASK")
    }
}
