package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreFederationKeyStore
import com.orion.assistant.core.AndroidOrionFederationIdentityService
import com.orion.assistant.core.OrionFederatedDevice
import com.orion.assistant.core.OrionPairingChallenge
import com.orion.assistant.core.OrionPairingInvitation
import com.orion.assistant.core.OrionPairingProtocol
import com.orion.assistant.core.OrionPairingStatus
import com.orion.assistant.core.OrionPeerTrustStore
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreFederationKeyStoreTest {
    private class Trust : OrionPeerTrustStore {
        private val peers = mutableMapOf<String, String>()
        override fun isTrusted(deviceId: String, keyId: String) = peers[deviceId] == keyId
        override fun pin(device: OrionFederatedDevice): Boolean {
            if (device.deviceId in peers) return false
            peers[device.deviceId] = device.signingKeyId
            return true
        }
        override fun revoke(deviceId: String, explicitlyApproved: Boolean): Boolean =
            explicitlyApproved && peers.remove(deviceId) != null
    }

    @Test
    fun identityServiceKeepsStableDeviceIdAndSigningIdentityAcrossInstances() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = AndroidOrionFederationIdentityService(context)
        val second = AndroidOrionFederationIdentityService(context)
        val identityA = first.loadOrCreateIdentity("ORION Android")
        val identityB = second.loadOrCreateIdentity("ORION Android")
        assertEquals(identityA.deviceId, identityB.deviceId)
        assertEquals(identityA.signingKeyId, identityB.signingKeyId)
        assertArrayEquals(identityA.keyAgreementPublicKey, identityB.keyAgreementPublicKey)

        val signer = first.signer(identityA)
        val message = "stable ORION identity".toByteArray()
        assertTrue(second.signatureVerifier().verify(identityA, message, signer(message)))
    }

    @Test
    fun interruptedDeviceIdAtomicWriteFailsClosedInsteadOfMintingNewIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = java.io.File(context.noBackupFilesDir, "orion-federation-device-id")
        val pending = java.io.File(base.absolutePath + ".new")
        try {
            pending.writeBytes(byteArrayOf(0x01, 0x02))
            val service = AndroidOrionFederationIdentityService(context)
            assertThrows(IllegalStateException::class.java) { service.existingDeviceId() }
            assertThrows(IllegalStateException::class.java) { service.loadOrCreateIdentity("ORION Android") }
        } finally {
            pending.delete()
        }
    }

    @Test
    fun keystoreIdentitySignsPairsAndDerivesSameDirectionalKey() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val providerA = AndroidKeystoreFederationKeyStore(context)
        val providerB = AndroidKeystoreFederationKeyStore(context)
        val suffix = UUID.randomUUID().toString()
        val idA = "device-A-$suffix"
        val idB = "device-B-$suffix"
        val a = providerA.createOrLoadIdentity(idA, "ORION Android A")
        val b = providerB.createOrLoadIdentity(idB, "ORION Android B")

        assertTrue(a.isValid())
        assertTrue(b.isValid())
        assertEquals(2, a.protocolVersion)
        assertEquals(2, b.protocolVersion)

        val message = "ORION Keystore signing test".toByteArray()
        val signature = providerA.sign(idA, message)
        assertEquals(64, signature.size)
        assertTrue(providerB.verify(a, message, signature))
        assertFalse(providerB.verify(a, message + byteArrayOf(1), signature))

        val invitation = OrionPairingInvitation.create(a, Instant.now())
        val nonce = ByteArray(32) { (it + 7).toByte() }
        val responderProof = OrionPairingProtocol.challengePayload(invitation, b, nonce)
        val initiatorProof = OrionPairingProtocol.initiatorProofPayload(invitation, b, nonce)
        val challenge = OrionPairingChallenge(
            invitation.invitationId, b, nonce,
            providerB.sign(idB, responderProof),
            providerA.sign(idA, initiatorProof)
        )
        val trust = Trust()
        val pairing = OrionPairingProtocol.verify(
            invitation, challenge, Instant.now(), providerA.signatureVerifier(), trust, true
        )
        assertEquals(OrionPairingStatus.PAIRED, pairing.status)

        val keyA = providerA.deriveSyncKey(a, b, idA, idB, 1)
        val keyB = providerB.deriveSyncKey(b, a, idA, idB, 1)
        assertArrayEquals(keyA, keyB)
        val reverse = providerA.deriveSyncKey(a, b, idB, idA, 1)
        assertFalse(keyA.contentEquals(reverse))

        val reopened = AndroidKeystoreFederationKeyStore(context).createOrLoadIdentity(idA, "ORION Android A")
        assertEquals(a.signingKeyId, reopened.signingKeyId)
        assertArrayEquals(a.keyAgreementPublicKey, reopened.keyAgreementPublicKey)
    }
}
