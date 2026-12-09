package com.orion.assistant

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreFederationKeyStore
import com.orion.assistant.core.AndroidOrionFederationIdentityService
import com.orion.assistant.core.MemoryDomain
import com.orion.assistant.core.MemoryRecord
import com.orion.assistant.core.OrionPairingChallenge
import com.orion.assistant.core.OrionPairingInvitation
import com.orion.assistant.core.OrionPairingProtocol
import com.orion.assistant.core.OrionSyncJournalResult
import com.orion.assistant.core.OrionSyncV1JsonCodec
import com.orion.assistant.core.PortableMemoryRecordCodec
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidOrionSyncBatchPublisherTest {
    @Test
    fun createsSignedAeadEnvelopeAndPersistsAckContextBeforeDelivery() {
        assumeTrue("ECDH identity v2 requires Android 12+", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val identities = AndroidOrionFederationIdentityService(context)
        val local = identities.loadOrCreateIdentity("ORION local publisher test")
        val remoteId = "android-test-" + UUID.randomUUID().toString()
        val keyStore = AndroidKeystoreFederationKeyStore(context)
        val remote = keyStore.createOrLoadIdentity(remoteId, "ORION remote publisher test")

        val invitation = OrionPairingInvitation.create(local, Instant.now())
        val nonce = ByteArray(OrionPairingInvitation.NONCE_BYTES).also(SecureRandom()::nextBytes)
        val challenge = OrionPairingChallenge(
            invitationId = invitation.invitationId,
            responder = remote,
            challengeNonce = nonce,
            signature = keyStore.sign(
                remote.deviceId, OrionPairingProtocol.challengePayload(invitation, remote, nonce)
            ),
            initiatorSignature = identities.signer(local)(
                OrionPairingProtocol.initiatorProofPayload(invitation, remote, nonce)
            )
        )
        assertEquals("PAIRED", identities.verifyAndPair(invitation, challenge, true).status.name)
        assertTrue(identities.grantPeerSyncAccess(
            remote.deviceId, remote.signingKeyId,
            setOf("sync:write"), setOf("KNOWLEDGE"), true
        ))

        val recordId = "c".repeat(32)
        val fingerprint = "b".repeat(64)
        val portableRecord = PortableMemoryRecordCodec.encode(
            MemoryRecord(
                id = recordId,
                domain = MemoryDomain.KNOWLEDGE,
                category = "reference",
                subject = "Publisher test",
                content = "Encrypted outbox fixture",
                createdAtEpochMillis = 100,
                updatedAtEpochMillis = 100,
                fingerprint = fingerprint
            )
        )
        val record = OrionSyncV1JsonCodec.BatchRecord(
            recordId, "KNOWLEDGE", fingerprint, portableRecord
        )
        val prepared = AndroidOrionSyncBatchPublisher(identities).prepareAndQueue(
            localIdentity = local,
            peerIdentity = remote,
            records = listOf(record),
            batchIndex = 0
        )
        assertNotNull(prepared)
        assertEquals(OrionSyncJournalResult.OK, prepared!!.journalResult)

        val outbox = identities.syncOutbox()
        val payload = outbox.loadForDelivery(prepared.batchId)
        assertNotNull(payload)
        assertEquals(prepared.batchDigest, payload!!.batchDigest)
        assertEquals("KNOWLEDGE", payload.domain)
        assertEquals(0L, payload.sequence)
        assertTrue(payload.sessionId.startsWith("session-"))
        assertTrue(payload.envelope.copyOfRange(0, "ORION-SYNC-AEAD".length)
            .contentEquals("ORION-SYNC-AEAD".toByteArray(Charsets.US_ASCII)))
        assertNotNull(outbox.expectationForDelivery(prepared.batchId))
    }
}
