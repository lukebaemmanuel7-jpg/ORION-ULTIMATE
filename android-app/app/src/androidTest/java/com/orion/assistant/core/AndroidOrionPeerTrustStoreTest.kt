package com.orion.assistant.core

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.util.UUID

class AndroidOrionPeerTrustStoreTest {
    @Test fun peerBindingRequiresExactFingerprintAndExplicitRevocation() {
        assumeTrue("Ed25519 Android Keystore requires API 33+", Build.VERSION.SDK_INT >= 33)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences("orion_federation_peer_bindings_v1", 0).edit().clear().commit()
        val manager = AndroidPortableDataKeyManager(context)
        val store = AndroidOrionPeerTrustStore(context, manager)
        val keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val encoded = keyPair.public.encoded
        val keyId = MessageDigest.getInstance("SHA-256").digest(encoded)
            .joinToString("") { "%02x".format(it) }
        val device = OrionFederatedDevice(
            deviceId = "peer-" + UUID.randomUUID().toString().replace("-", ""),
            displayName = "Test peer",
            signingKeyId = keyId,
            signingPublicKey = encoded
        )

        assertTrue(device.isValid())
        assertTrue(store.pin(device))
        assertTrue(store.isTrusted(device.deviceId, keyId))
        assertFalse(store.isTrusted(device.deviceId, "0".repeat(64)))
        val prefs = context.getSharedPreferences("orion_federation_peer_bindings_v1", 0)
        val original = prefs.getString("bindings", null)!!
        assertTrue(prefs.edit().putString("bindings", original.replace(keyId, "0".repeat(64))).commit())
        assertFalse(store.isTrusted(device.deviceId, keyId))
        assertTrue(prefs.edit().putString("bindings", original).commit())
        assertFalse(store.revoke(device.deviceId, false))
        assertTrue(store.revoke(device.deviceId, true))
        assertFalse(store.isTrusted(device.deviceId, keyId))
    }
}
