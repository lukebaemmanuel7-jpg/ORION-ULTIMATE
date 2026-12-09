package com.orion.assistant

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreFederationKeyStore
import com.orion.assistant.core.AndroidOrionFederationIdentityService
import com.orion.assistant.core.OrionPairingChallenge
import com.orion.assistant.core.OrionPairingInvitation
import com.orion.assistant.core.OrionPairingProtocol
import com.orion.assistant.core.OrionSyncAckExpectation
import com.orion.assistant.core.OrionSyncV1JsonCodec
import com.orion.assistant.core.OrionSyncWireCipher
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidOrionSyncAckVerifierTest {
    @Test
    fun acceptsPinnedSignedAckOnlyForGrantedDomainAndExactContext() {
        assumeTrue("ECDH identity v2 requires Android 12+", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val identities = AndroidOrionFederationIdentityService(context)
        val local = identities.loadOrCreateIdentity("ORION local test")
        val remoteId = "android-test-" + UUID.randomUUID().toString()
        val keystore = AndroidKeystoreFederationKeyStore(context)
        val remote = keystore.createOrLoadIdentity(remoteId, "ORION remote test")

        val invitation = OrionPairingInvitation.create(local, Instant.now())
        val nonce = ByteArray(OrionPairingInvitation.NONCE_BYTES).also(SecureRandom()::nextBytes)
        val challengePayload = OrionPairingProtocol.challengePayload(invitation, remote, nonce)
        val initiatorPayload = OrionPairingProtocol.initiatorProofPayload(invitation, remote, nonce)
        val challenge = OrionPairingChallenge(
            invitationId = invitation.invitationId,
            responder = remote,
            challengeNonce = nonce,
            signature = keystore.sign(remote.deviceId, challengePayload),
            initiatorSignature = identities.signer(local)(initiatorPayload)
        )
        assertTrue(identities.verifyAndPair(invitation, challenge, explicitlyApproved = true).status.name == "PAIRED")
        assertTrue(identities.grantPeerSyncAccess(
            deviceId = remote.deviceId,
            signingKeyId = remote.signingKeyId,
            permissions = setOf("sync:read"),
            allowedDomains = setOf("KNOWLEDGE"),
            explicitlyApproved = true
        ))

        val session = "session-" + UUID.randomUUID().toString().replace("-", "")
        val batchId = "batch-" + UUID.randomUUID().toString().replace("-", "")
        val digest = "d".repeat(64)
        val skeleton = OrionSyncV1JsonCodec.Ack(
            senderDeviceId = remote.deviceId,
            senderKeyId = remote.signingKeyId,
            recipientDeviceId = local.deviceId,
            sessionId = session,
            sequence = 1L,
            batchId = batchId,
            batchDigest = digest,
            signature = ByteArray(64),
            canonicalBytes = byteArrayOf()
        )
        val signature = keystore.sign(
            remote.deviceId, OrionSyncV1JsonCodec.ackSigningPayload(skeleton)
        )
        val rawAck = OrionSyncV1JsonCodec.encodeAck(
            remote.deviceId, remote.signingKeyId, local.deviceId,
            session, 1L, batchId, digest, signature
        )
        val expectation = OrionSyncAckExpectation(
            sessionId = session,
            sequence = 1L,
            batchId = batchId,
            batchDigest = digest,
            domain = "KNOWLEDGE"
        )

        val remoteToLocalKey = identities.deriveSyncKey(
            local, remote, remote.deviceId, local.deviceId, 1
        )
        val remoteEncryptor = OrionSyncWireCipher(
            activeKeyVersion = { 1 },
            keyResolver = { _, _, _, _ -> remoteToLocalKey.copyOf() }
        )
        val encryptedAck = remoteEncryptor.encrypt(
            rawAck, remote.deviceId, local.deviceId, session, 1L
        )
        val localDecryptor = OrionSyncWireCipher(
            activeKeyVersion = { 1 },
            keyResolver = { _, version, sender, recipient ->
                identities.deriveSyncKey(local, remote, sender, recipient, version)
            }
        )
        val decryptedAck = localDecryptor.decrypt(
            encryptedAck, remote.deviceId, local.deviceId, session, 1L
        )
        assertArrayEquals(rawAck, decryptedAck)
        val verifier = identities.syncAckVerifier()
        assertTrue(verifier.verify(decryptedAck, remote, local.deviceId, expectation))
        assertTrue(verifier.verify(decryptedAck, remote, local.deviceId, expectation))
        assertTrue(!verifier.verify(
            rawAck, remote, local.deviceId, expectation.copy(batchDigest = "e".repeat(64))
        ))
        assertTrue(!verifier.verify(
            rawAck, remote, local.deviceId, expectation.copy(domain = "DOCUMENT")
        ))
    }
}
