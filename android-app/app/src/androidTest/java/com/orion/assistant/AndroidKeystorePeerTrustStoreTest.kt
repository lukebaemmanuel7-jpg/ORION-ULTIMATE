package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreFederationKeyStore
import com.orion.assistant.core.AndroidKeystorePeerTrustStore
import com.orion.assistant.core.OrionFederatedDevice
import java.io.File
import java.util.UUID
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
            explicitlyApproved = true
        ))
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
