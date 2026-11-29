package com.orion.assistant.core

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class AndroidPortableDataKeyManagerTest {
    @Test fun androidKeystoreCreatesNonExportableAes256AndRoundTripsGcm() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = AndroidPortableDataKeyManager(context)
        val material = manager.getOrCreateEncryptionKey(41)
        assertEquals("AES", material.key.algorithm)
        assertNull("Keystore AES key must be non-exportable", material.key.encoded)

        val plaintext = "ORION portable data key self-test".toByteArray()
        val aad = "bundle-41/memory/profile.json".toByteArray()
        val encrypted = ByteArrayOutputStream()
        PortableDataBundleCrypto.encrypt(
            ByteArrayInputStream(plaintext), encrypted, material.key, aad, 4096
        )
        val decrypted = ByteArrayOutputStream()
        PortableDataBundleCrypto.decrypt(
            ByteArrayInputStream(encrypted.toByteArray()), decrypted, material.key, aad, 4096
        )
        assertArrayEquals(plaintext, decrypted.toByteArray())
    }

    @Test fun androidKeystoreEd25519SigningIdentityIsStableAndNonExportable() {
        assumeTrue("Ed25519 Android Keystore requires API 33+", Build.VERSION.SDK_INT >= 33)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = AndroidPortableDataKeyManager(context)
        val first = manager.getOrCreateSigningKey()
        val second = manager.getOrCreateSigningKey()
        assertEquals(first.version, second.version)
        assertEquals(first.keyId, second.keyId)
        assertNotNull(first.privateKey)
        assertTrue(first.publicKey.algorithm.equals("EdDSA", true) ||
            first.publicKey.algorithm.equals("Ed25519", true))
        assertNull("Private key must be non-exportable", first.privateKey.encoded)
    }

    @Test fun historyAnchorRejectsModifiedOrOlderHistory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = AndroidPortableDataKeyManager(context)
        val anchor = manager.SnapshotHistoryAnchor()
        val previous = anchor.currentSnapshotHistory()
        val priorIds = previous?.first.orEmpty()
        val priorGeneration = previous?.second ?: 0L
        val additions = listOf(
            java.util.UUID.randomUUID().toString().replace("-", ""),
            java.util.UUID.randomUUID().toString().replace("-", "")
        )
        val ids = priorIds + additions
        val generation = priorGeneration + additions.size
        assertTrue(anchor.recordSnapshotHistory(ids, generation))
        assertTrue(anchor.verifySnapshotHistory(ids, generation))
        assertTrue(!anchor.verifySnapshotHistory(priorIds, priorGeneration))
        assertTrue(!anchor.recordSnapshotHistory(priorIds + additions.take(1), generation + 1L))
    }
}
