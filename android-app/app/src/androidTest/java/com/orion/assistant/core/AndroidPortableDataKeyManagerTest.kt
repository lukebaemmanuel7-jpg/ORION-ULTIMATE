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
        val material = manager.getOrCreateEncryptionKey()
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


    @Test fun payloadEncryptionBindsBundlePathAndKeyVersion() {
        val manager = AndroidPortableDataKeyManager(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        val bundle = java.util.UUID.randomUUID().toString().replace("-", "")
        val version = manager.activeEncryptionVersion
        val plaintext = "portable ORION payload".toByteArray()
        val encrypted = ByteArrayOutputStream()
        manager.encryptPayload(
            ByteArrayInputStream(plaintext), encrypted, bundle, "memory/profile.json", version, 4096
        )
        val decrypted = ByteArrayOutputStream()
        manager.decryptPayloadToStaging(
            ByteArrayInputStream(encrypted.toByteArray()), decrypted,
            bundle, "memory/profile.json", version, 4096
        )
        assertArrayEquals(plaintext, decrypted.toByteArray())

        val wrongPathOutput = ByteArrayOutputStream()
        var rejected = false
        try {
            manager.decryptPayloadToStaging(
                ByteArrayInputStream(encrypted.toByteArray()), wrongPathOutput,
                bundle, "documents/profile.json", version, 4096
            )
        } catch (_: Exception) {
            rejected = true
        }
        assertTrue("Ciphertext must not be swappable between data paths", rejected)
        assertTrue(!manager.payloadAad(bundle, "memory/profile.json", version)
            .contentEquals(manager.payloadAad(bundle, "memory/profile.json", version + 1)))
    }

    @Test fun encryptionKeyRotationRetainsOldDecryptorUntilExplicitRetirement() {
        val manager = AndroidPortableDataKeyManager(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        manager.rotateEncryptionKey() // Isolate this generation from all older persisted memory rows.
        val oldVersion = manager.activeEncryptionVersion
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testDatabase = "android-universal-memory-" + java.util.UUID.randomUUID().toString().replace("-", "") + ".db"
        val repository = AndroidEncryptedUniversalMemoryRepository(context, testDatabase)
        val bundle = java.util.UUID.randomUUID().toString().replace("-", "")
        val clear = "rotation continuity".toByteArray()
        val ciphertext = ByteArrayOutputStream()
        manager.encryptPayload(
            ByteArrayInputStream(clear), ciphertext, bundle, "memory/rotation.json", oldVersion, 4096
        )

        val rotation = manager.rotateEncryptionKey()
        assertEquals(oldVersion, rotation.previousVersion)
        assertEquals(oldVersion + 1, rotation.activeVersion)
        assertEquals(rotation.activeVersion, manager.activeEncryptionVersion)

        val recovered = ByteArrayOutputStream()
        manager.decryptPayloadToStaging(
            ByteArrayInputStream(ciphertext.toByteArray()), recovered,
            bundle, "memory/rotation.json", oldVersion, 4096
        )
        assertArrayEquals(clear, recovered.toByteArray())
        assertTrue(!manager.revokeEncryptionKey(oldVersion, repository, explicitlyApproveRevocation = false))
        assertTrue(manager.revokeEncryptionKey(oldVersion, repository, explicitlyApproveRevocation = true))
        assertTrue(!manager.keyInventory().encryptionVersions.contains(oldVersion))
        repository.close()
    }

    @Test fun payloadAadRejectsTraversalAndNonCanonicalNames() {
        val manager = AndroidPortableDataKeyManager(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        val bundle = "a".repeat(32)
        val version = manager.activeEncryptionVersion
        listOf("../secrets.txt", "/memory/a.json", "memory//a.json",
            "memory/./a.json", "memory/.hidden", "memory\\\\a.json").forEach { path ->
            var rejected = false
            try { manager.payloadAad(bundle, path, version) }
            catch (_: IllegalArgumentException) { rejected = true }
            assertTrue("Expected unsafe path to be rejected: $path", rejected)
        }
    }

    @Test fun keyInventoryReportsGeneratedKeySecurityProperties() {
        val manager = AndroidPortableDataKeyManager(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        val material = manager.getOrCreateEncryptionKey()
        val inventory = manager.keyInventory()
        assertTrue(inventory.encryptionVersions.contains(material.version))
        assertTrue(material.version > 0)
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
    @Test fun signingKeyRotationKeepsOldVerifierUntilExplicitRevocation() {
        assumeTrue("Ed25519 Android Keystore requires API 33+", Build.VERSION.SDK_INT >= 33)
        val manager = AndroidPortableDataKeyManager(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        val old = manager.getOrCreateSigningKey()
        val next = manager.rotateSigningKey()
        assertTrue(next.version > old.version)
        assertNotNull(manager.getSigningPublicKey(old.version))
        assertNotNull(manager.getSigningPublicKey(next.version))
        assertTrue(manager.revokeSigningKey(old.version, true))
        assertNull(manager.getSigningPublicKey(old.version))
        assertNotNull(manager.getSigningPublicKey(next.version))
    }

    @Test fun missingEncryptionKeyIsNotSilentlyRegeneratedDuringDecrypt() {
        val manager = AndroidPortableDataKeyManager(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        val inventory = manager.keyInventory()
        val missingVersion = (10_000 downTo 1)
            .firstOrNull { it !in inventory.encryptionVersions }
            ?: return
        assertNull(manager.getExistingEncryptionKey(missingVersion))
        var rejected = false
        try {
            manager.decryptPayloadToStaging(
                ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(),
                java.util.UUID.randomUUID().toString().replace("-", ""),
                "memory/missing.json", missingVersion, 128
            )
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue(rejected)
        assertNull(manager.getExistingEncryptionKey(missingVersion))
    }

    @Test fun peerSigningKeysRequireIndependentFingerprintAndMacProtectedPin() {
        assumeTrue("Ed25519 public-key parsing requires API 33+", Build.VERSION.SDK_INT >= 33)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = AndroidPortableDataKeyManager(context)
        val pair = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val publicBytes = pair.public.encoded
        val fingerprint = PortableDataBundleSignature.keyId(pair.public)

        assertTrue(manager.pinTrustedSigningPublicKey(publicBytes, fingerprint))
        assertTrue(manager.getPinnedTrustedSigningPublicKey(fingerprint) != null)
        assertTrue(!manager.pinTrustedSigningPublicKey(publicBytes, "0".repeat(64)))
        assertTrue(!manager.revokePinnedTrustedSigningPublicKey(fingerprint, false))
        assertTrue(manager.revokePinnedTrustedSigningPublicKey(fingerprint, true))
        assertNull(manager.getPinnedTrustedSigningPublicKey(fingerprint))
    }

    @Test fun tamperedPeerTrustRegistryFailsClosed() {
        assumeTrue("Ed25519 public-key parsing requires API 33+", Build.VERSION.SDK_INT >= 33)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = AndroidPortableDataKeyManager(context)
        val pair = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val bytes = pair.public.encoded
        val id = PortableDataBundleSignature.keyId(pair.public)
        assertTrue(manager.pinTrustedSigningPublicKey(bytes, id))

        val prefs = context.getSharedPreferences("orion_keystore_metadata_v1", android.content.Context.MODE_PRIVATE)
        val original = prefs.getString("trusted_signing_keys_v1", null)
        assertTrue(original != null)
        try {
            prefs.edit().putString("trusted_signing_keys_v1", original!!.replace(id, "0".repeat(64))).commit()
            assertNull(manager.getPinnedTrustedSigningPublicKey(id))
            assertTrue(!manager.pinTrustedSigningPublicKey(bytes, id))
        } finally {
            prefs.edit().putString("trusted_signing_keys_v1", original).commit()
            manager.revokePinnedTrustedSigningPublicKey(id, true)
        }
    }
    @Test fun strongBoxRequestNeverSilentlyFallsBackToOrdinaryKeystore() {
        val manager = AndroidPortableDataKeyManager(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        val previous = manager.activeEncryptionVersion
        val next = previous + 1
        try {
            manager.rotateEncryptionKey(requireStrongBox = true)
            val created = manager.getExistingEncryptionKey(next)
            assertNotNull(created)
            assertTrue(created!!.strongBoxBacked)
            assertEquals("STRONGBOX", created.securityLevel)
        } catch (_: Exception) {
            assertEquals(previous, manager.activeEncryptionVersion)
            assertNull(manager.getExistingEncryptionKey(next))
        }
    }

    @Test fun revokingActiveSigningIdentityPreparesSuccessorBeforeRemoval() {
        assumeTrue("Ed25519 Android Keystore requires API 33+", Build.VERSION.SDK_INT >= 33)
        val manager = AndroidPortableDataKeyManager(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        val current = manager.getOrCreateSigningKey()
        assertTrue(manager.revokeSigningKey(current.version, true))
        val successor = manager.getOrCreateSigningKey()
        assertTrue(successor.version > current.version)
        assertNotNull(manager.getSigningPublicKey(successor.version))
        assertNull(manager.getSigningPublicKey(current.version))
    }

}
