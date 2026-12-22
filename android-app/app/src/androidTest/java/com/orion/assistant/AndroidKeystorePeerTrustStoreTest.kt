package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreFederationKeyStore
import com.orion.assistant.core.AndroidKeystorePeerTrustStore
import com.orion.assistant.core.AndroidOrionFederationIdentityService
import com.orion.assistant.core.OrionPairingChallenge
import com.orion.assistant.core.OrionPairingProtocol
import com.orion.assistant.core.OrionFederatedDevice
import java.io.File
import java.util.UUID
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystorePeerTrustStoreTest {
    @Test
    fun trustAndDomainConsentPersistEncryptedAndRequireExplicitApproval() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val keys = AndroidKeystoreFederationKeyStore(context)
        val suffix = UUID.randomUUID().toString()
        val peer = keys.createOrLoadIdentity("peer-trust-test-$suffix", "Trusted peer")
        val trust = AndroidKeystorePeerTrustStore(context)

        assertTrue(trust.pin(peer))
        assertTrue(trust.isTrusted(peer.deviceId, peer.signingKeyId))
        assertFalse(trust.grantSyncAccess(
            peer.deviceId, peer.signingKeyId,
            setOf("sync:write"), setOf("KNOWLEDGE"), explicitlyApproved = false
        ))
        assertTrue(trust.grantSyncAccess(
            peer.deviceId, peer.signingKeyId,
            setOf("sync:read", "sync:write"),
            setOf("KNOWLEDGE", "DOCUMENT"),
            explicitlyApproved = true, authorizationTtlSeconds = 60L
        ))
        val firstExpiry = trust.listTrustedPeers().single { it.device.deviceId == peer.deviceId }
            .expiresAtEpochSeconds
        val grantTime = System.currentTimeMillis() / 1000L
        assertTrue(trust.grantSyncAccess(
            peer.deviceId, peer.signingKeyId,
            setOf("sync:read", "sync:write"), setOf("KNOWLEDGE", "DOCUMENT"),
            explicitlyApproved = true, authorizationTtlSeconds = 120L
        ))
        val grant = trust.listTrustedPeers().single { it.device.deviceId == peer.deviceId }
        val grantObservedAt = System.currentTimeMillis() / 1000L
        assertTrue("An explicitly approved renewal must extend the prior short grant.",
            grant.expiresAtEpochSeconds > firstExpiry)
        // The implementation reads wall-clock seconds during the grant operation.
        // Bound against the post-operation observation to avoid a one-second rollover race.
        assertTrue(grant.expiresAtEpochSeconds <= grantObservedAt + 120L)
        assertTrue(trust.isAuthorized(peer.deviceId, peer.signingKeyId, "sync:write", "KNOWLEDGE"))
        assertFalse(trust.isAuthorized(peer.deviceId, peer.signingKeyId, "sync:write", "PERSONAL"))

        val file = File(context.noBackupFilesDir, "orion-peer-trust.enc")
        assertTrue(file.isFile)
        val raw = file.readBytes()
        assertFalse(raw.toString(Charsets.ISO_8859_1).contains(peer.deviceId))

        val restored = AndroidKeystorePeerTrustStore(context)
        assertTrue(restored.isTrusted(peer.deviceId, peer.signingKeyId))
        assertTrue(restored.isAuthorized(peer.deviceId, peer.signingKeyId, "sync:read", "DOCUMENT"))
        assertFalse(restored.revoke(peer.deviceId, explicitlyApproved = false))
        assertTrue(restored.isTrusted(peer.deviceId, peer.signingKeyId))
        assertTrue(restored.revoke(peer.deviceId, explicitlyApproved = true))
        assertFalse(restored.isTrusted(peer.deviceId, peer.signingKeyId))
        // Revocation retains an encrypted tombstone while removing every granted scope.
        assertFalse(restored.isAuthorized(
            peer.deviceId, peer.signingKeyId, "sync:read", "DOCUMENT"
        ))
        assertFalse(restored.isAuthorized(
            peer.deviceId, peer.signingKeyId, "sync:write", "KNOWLEDGE"
        ))

        val afterRestart = AndroidKeystorePeerTrustStore(context)
        assertFalse(afterRestart.isTrusted(peer.deviceId, peer.signingKeyId))
        assertFalse(afterRestart.isAuthorized(
            peer.deviceId, peer.signingKeyId, "sync:read", "DOCUMENT"
        ))
        try {
            afterRestart.pin(peer)
            throw AssertionError("A revoked identity must not be silently re-paired.")
        } catch (_: IllegalArgumentException) {
            // The encrypted tombstone prevents resurrection of the same device identity.
        }
        assertFalse(afterRestart.isTrusted(peer.deviceId, peer.signingKeyId))
    }

    @Test
    fun signedFederationRevocationAtomicallyPersistsTombstoneAndReplayMarker() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val keys = AndroidKeystoreFederationKeyStore(context)
        val suffix = UUID.randomUUID().toString()
        val issuer = keys.createOrLoadIdentity("revocation-admin-$suffix", "ORION authority")
        val target = keys.createOrLoadIdentity("revocation-target-$suffix", "ORION peer")
        val secondTarget = keys.createOrLoadIdentity("revocation-target-two-$suffix", "ORION peer two")
        val service = AndroidOrionFederationIdentityService(context)
        val trust = service.peerTrustStore()
        assertTrue(trust.pin(issuer))
        assertTrue(trust.pin(target))
        assertTrue(trust.pin(secondTarget))

        val unsigned = com.orion.assistant.core.OrionFederationRevocation(
            issuer, target.deviceId, target.signingKeyId,
            UUID.randomUUID().toString(), 1L, System.currentTimeMillis() / 1000L,
            ByteArray(64)
        )
        val signed = unsigned.copy(
            signature = keys.sign(issuer.deviceId, unsigned.signingPayload())
        )
        val authority = { candidate: OrionFederatedDevice ->
            candidate.deviceId == issuer.deviceId &&
                candidate.signingKeyId == issuer.signingKeyId
        }
        assertEquals(
            com.orion.assistant.core.OrionRevocationApplyResult.APPLIED,
            service.applyFederationRevocation(signed, authority)
        )
        assertFalse(trust.isTrusted(target.deviceId, target.signingKeyId))
        assertFalse(trust.isAuthorized(target.deviceId, target.signingKeyId, "sync:read", "DOCUMENT"))
        val futureUnsigned = unsigned.copy(
            targetDeviceId = secondTarget.deviceId,
            targetSigningKeyId = secondTarget.signingKeyId,
            eventId = UUID.randomUUID().toString(),
            registryVersion = 2L,
            issuedAtEpochSeconds = System.currentTimeMillis() / 1000L + 600L,
            signature = ByteArray(64)
        )
        val future = futureUnsigned.copy(
            signature = keys.sign(issuer.deviceId, futureUnsigned.signingPayload())
        )
        assertEquals(
            com.orion.assistant.core.OrionRevocationApplyResult.REJECTED,
            service.applyFederationRevocation(future, authority)
        )
        assertTrue(trust.isTrusted(secondTarget.deviceId, secondTarget.signingKeyId))
        val staleUnsigned = unsigned.copy(
            targetDeviceId = secondTarget.deviceId,
            targetSigningKeyId = secondTarget.signingKeyId,
            eventId = UUID.randomUUID().toString(),
            registryVersion = 3L,
            signature = ByteArray(64)
        )
        val stale = staleUnsigned.copy(
            signature = keys.sign(issuer.deviceId, staleUnsigned.signingPayload())
        )
        assertEquals(
            com.orion.assistant.core.OrionRevocationApplyResult.STALE_REGISTRY_VERSION,
            service.applyFederationRevocation(stale, authority)
        )
        assertTrue(trust.isTrusted(secondTarget.deviceId, secondTarget.signingKeyId))
        assertEquals(
            com.orion.assistant.core.OrionRevocationApplyResult.ALREADY_APPLIED,
            service.applyFederationRevocation(signed, authority)
        )

        val changedUnsigned = unsigned.copy(
            issuedAtEpochSeconds = unsigned.issuedAtEpochSeconds + 1L,
            signature = ByteArray(64)
        )
        val changed = changedUnsigned.copy(
            signature = keys.sign(issuer.deviceId, changedUnsigned.signingPayload())
        )
        assertEquals(
            com.orion.assistant.core.OrionRevocationApplyResult.REJECTED,
            service.applyFederationRevocation(changed, authority)
        )
        val reopened = AndroidKeystorePeerTrustStore(context)
        assertFalse(reopened.isTrusted(target.deviceId, target.signingKeyId))
        val reopenedService = AndroidOrionFederationIdentityService(context)
        assertEquals(
            com.orion.assistant.core.OrionRevocationApplyResult.ALREADY_APPLIED,
            reopenedService.applyFederationRevocation(signed, authority)
        )
        try {
            reopened.pin(target)
            throw AssertionError("A federated revocation tombstone must prevent identity resurrection.")
        } catch (_: IllegalArgumentException) {
            // Expected: the encrypted tombstone and replay marker survived reload.
        }
        assertFalse(reopened.isTrusted(target.deviceId, target.signingKeyId))
    }

    @Test
    fun authorizedTransportSectionIsSerializedWithPeerRevocation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val keys = AndroidKeystoreFederationKeyStore(context)
        val peer = keys.createOrLoadIdentity(
            "peer-revocation-race-${UUID.randomUUID()}", "ORION peer"
        )
        val trust = AndroidKeystorePeerTrustStore(context)
        assertTrue(trust.pin(peer))
        assertTrue(trust.grantSyncAccess(
            peer.deviceId, peer.signingKeyId,
            setOf("sync:read"), setOf("KNOWLEDGE"),
            explicitlyApproved = true, authorizationTtlSeconds = 300L
        ))

        val sendEntered = CountDownLatch(1)
        val allowSendToFinish = CountDownLatch(1)
        val revokeFinished = CountDownLatch(1)
        val postRevokeOperationRan = AtomicBoolean(false)
        val sendThread = Thread {
            trust.withAuthorizedPeer(peer, "sync:read", "KNOWLEDGE") {
                sendEntered.countDown()
                check(allowSendToFinish.await(5, TimeUnit.SECONDS))
                "transport-finished"
            }
        }
        sendThread.start()
        assertTrue(sendEntered.await(5, TimeUnit.SECONDS))

        val revokeThread = Thread {
            assertTrue(trust.revoke(peer.deviceId, explicitlyApproved = true))
            revokeFinished.countDown()
        }
        revokeThread.start()

        // Revocation cannot commit halfway through an already-authorized exchange.
        assertFalse(revokeFinished.await(150, TimeUnit.MILLISECONDS))
        allowSendToFinish.countDown()
        sendThread.join(5000)
        revokeThread.join(5000)
        assertTrue(revokeFinished.await(1, TimeUnit.SECONDS))

        val afterRevocation = trust.withAuthorizedPeer(
            peer, "sync:read", "KNOWLEDGE"
        ) {
            postRevokeOperationRan.set(true)
        }
        assertEquals(null, afterRevocation)
        assertFalse(postRevokeOperationRan.get())
        assertFalse(trust.isAuthorized(
            peer.deviceId, peer.signingKeyId, "sync:read", "KNOWLEDGE"
        ))
    }

    @Test
    fun localRevocationFacadeRequiresApprovalAndRetriesDurableCleanup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val keys = AndroidKeystoreFederationKeyStore(context)
        val peer = keys.createOrLoadIdentity(
            "peer-local-revoke-${UUID.randomUUID()}", "ORION peer"
        )
        val service = AndroidOrionFederationIdentityService(context)
        assertTrue(service.peerTrustStore().pin(peer))
        assertEquals(
            com.orion.assistant.core.OrionRevocationApplyResult.REJECTED,
            service.revokePeer(peer.deviceId, explicitlyApproved = false)
        )
        assertTrue(service.peerTrustStore().isTrusted(peer.deviceId, peer.signingKeyId))
        assertEquals(
            com.orion.assistant.core.OrionRevocationApplyResult.APPLIED,
            service.revokePeer(peer.deviceId, explicitlyApproved = true)
        )
        assertFalse(service.peerTrustStore().isTrusted(peer.deviceId, peer.signingKeyId))
        assertTrue(service.retryRevokedPeerCleanup(peer.deviceId))
        assertEquals(
            com.orion.assistant.core.OrionRevocationApplyResult.ALREADY_APPLIED,
            service.revokePeer(peer.deviceId, explicitlyApproved = true)
        )
    }

    @Test
    fun pairingServiceRequiresExplicitApprovalBeforePinningAndGrantingScopes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val localService = AndroidOrionFederationIdentityService(context)
        val local = localService.loadOrCreateIdentity("ORION local")
        val peerKeys = AndroidKeystoreFederationKeyStore(context)
        val peerId = "peer-pairing-" + UUID.randomUUID().toString()
        val peer = peerKeys.createOrLoadIdentity(peerId, "ORION peer")
        val invitation = localService.createPairingInvitation("ORION local")
        val nonce = ByteArray(32) { (it + 11).toByte() }
        val responderPayload = OrionPairingProtocol.challengePayload(invitation, peer, nonce)
        val initiatorPayload = OrionPairingProtocol.initiatorProofPayload(invitation, peer, nonce)
        val challenge = OrionPairingChallenge(
            invitation.invitationId, peer, nonce,
            peerKeys.sign(peer.deviceId, responderPayload),
            localService.signer(local)(initiatorPayload)
        )

        val pending = localService.verifyAndPair(invitation, challenge, explicitlyApproved = false)
        assertEquals(com.orion.assistant.core.OrionPairingStatus.APPROVAL_REQUIRED, pending.status)
        assertFalse(localService.peerTrustStore().isTrusted(peer.deviceId, peer.signingKeyId))

        val paired = localService.verifyAndPair(invitation, challenge, explicitlyApproved = true)
        assertEquals(com.orion.assistant.core.OrionPairingStatus.PAIRED, paired.status)
        assertTrue(localService.peerTrustStore().isTrusted(peer.deviceId, peer.signingKeyId))
        assertFalse(localService.grantPeerSyncAccess(
            peer.deviceId, peer.signingKeyId, setOf("sync:write"),
            setOf("KNOWLEDGE"), explicitlyApproved = false
        ))
        assertTrue(localService.grantPeerSyncAccess(
            peer.deviceId, peer.signingKeyId, setOf("sync:read", "sync:write"),
            setOf("KNOWLEDGE", "DOCUMENT"), explicitlyApproved = true
        ))
        assertTrue(localService.peerTrustStore().isAuthorized(
            peer.deviceId, peer.signingKeyId, "sync:write", "KNOWLEDGE"
        ))
    }

    @Test
    fun pinnedDeviceIdCannotBeReboundToAnotherSigningKey() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val keys = AndroidKeystoreFederationKeyStore(context)
        val suffix = UUID.randomUUID().toString()
        val first = keys.createOrLoadIdentity("peer-trust-a-$suffix", "Peer")
        val second = keys.createOrLoadIdentity("peer-trust-b-$suffix", "Other")
        val substituted = OrionFederatedDevice(
            first.deviceId, first.displayName, second.signingKeyId,
            second.signingPublicKey, second.protocolVersion, second.keyAgreementPublicKey
        )
        val trust = AndroidKeystorePeerTrustStore(context)
        trust.pin(first)
        try {
            trust.pin(substituted)
            throw AssertionError("Fingerprint substitution must be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected fail-closed behavior.
        }
    }
}
