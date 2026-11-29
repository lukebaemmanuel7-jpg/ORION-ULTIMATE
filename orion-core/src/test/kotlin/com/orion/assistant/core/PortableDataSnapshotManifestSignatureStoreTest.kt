package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPairGenerator
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableDataSnapshotManifestSignatureStoreTest {
    private fun withRoot(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("orion-snapshot-signature-test")
        try { block(root) } finally {
            Files.walk(root).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun createSnapshot(root: Path): String {
        val data = root.resolve("data/memory")
        Files.createDirectories(data)
        Files.writeString(data.resolve("profile.json"), "signed snapshot")
        val manifest = PortableDataSnapshotStore(root)
            .createSnapshot(System.currentTimeMillis()).manifest ?: error("Snapshot creation failed.")
        return manifest.snapshotId
    }

    @Test fun signsAndVerifiesExactCanonicalManifest() = withRoot { root ->
        val snapshotId = createSnapshot(root)
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val store = PortableDataSnapshotManifestSignatureStore(root, pair.public)
        assertTrue(store.signSnapshot(snapshotId, pair.private, pair.public))
        assertTrue(store.verifySnapshot(snapshotId))
    }

    @Test fun refusesMismatchedSigningKeyPair() = withRoot { root ->
        val snapshotId = createSnapshot(root)
        val trusted = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val wrong = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val store = PortableDataSnapshotManifestSignatureStore(root, trusted.public)
        assertFalse(store.signSnapshot(snapshotId, wrong.private, trusted.public))
        assertFalse(store.verifySnapshot(snapshotId))
    }

    @Test fun rejectsSignatureVerifiedByDifferentPublicKey() = withRoot { root ->
        val snapshotId = createSnapshot(root)
        val trusted = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val signer = PortableDataSnapshotManifestSignatureStore(root, trusted.public)
        assertTrue(signer.signSnapshot(snapshotId, trusted.private, trusted.public))
        assertFalse(PortableDataSnapshotManifestSignatureStore(root, other.public)
            .verifySnapshot(snapshotId))
    }

    @Test fun tamperedSignatureSidecarIsRejected() = withRoot { root ->
        val snapshotId = createSnapshot(root)
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val store = PortableDataSnapshotManifestSignatureStore(root, pair.public)
        assertTrue(store.signSnapshot(snapshotId, pair.private, pair.public))
        Files.writeString(root.resolve(".orion-snapshots/signatures/$snapshotId.sig"), "tampered")
        assertFalse(store.verifySnapshot(snapshotId))
    }

    @Test fun signedManifestAloneDoesNotProveHistoryCompleteness() = withRoot { root ->
        val snapshotId = createSnapshot(root)
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val store = PortableDataSnapshotManifestSignatureStore(root, pair.public)
        assertTrue(store.signSnapshot(snapshotId, pair.private, pair.public))
        assertFalse(store.verifyHistory(listOf(snapshotId), 1L))
    }

    @Test fun existingSignatureCannotBeSilentlyReplaced() = withRoot { root ->
        val snapshotId = createSnapshot(root)
        val first = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val second = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val store = PortableDataSnapshotManifestSignatureStore(root, first.public)
        assertTrue(store.signSnapshot(snapshotId, first.private, first.public))
        assertFalse(store.signSnapshot(snapshotId, second.private, second.public))
        assertTrue(store.verifySnapshot(snapshotId))
    }
}
    @Test fun verifiesHistoricalSignaturesAcrossKeyRotationAndAnchorsCompleteChain() = withRoot { root ->
        val data = root.resolve("data/memory")
        Files.createDirectories(data)
        Files.writeString(data.resolve("profile.json"), "generation one")
        val first = PortableDataSnapshotStore(root)
            .createSnapshot(System.currentTimeMillis()).manifest ?: error("First snapshot failed.")
        Files.writeString(data.resolve("profile.json"), "generation two")
        val second = PortableDataSnapshotStore(root)
            .createSnapshot(System.currentTimeMillis() + 1).manifest ?: error("Second snapshot failed.")

        val oldSigner = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val newSigner = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        assertTrue(PortableDataSnapshotManifestSignatureStore(root, oldSigner.public)
            .signSnapshot(first.snapshotId, oldSigner.private, oldSigner.public))
        assertTrue(PortableDataSnapshotManifestSignatureStore(root, newSigner.public)
            .signSnapshot(second.snapshotId, newSigner.private, newSigner.public))

        val anchor = TestHistoryAnchor()
        val verifier = PortableDataSnapshotManifestSignatureStore(
            root, newSigner.public, anchor, listOf(oldSigner.public)
        )
        assertTrue(verifier.verifySnapshot(first.snapshotId))
        assertTrue(verifier.verifySnapshot(second.snapshotId))
        assertTrue(verifier.recordVerifiedSnapshotHistory(
            listOf(first.snapshotId, second.snapshotId), 2L
        ))
        assertTrue(verifier.verifyHistory(listOf(first.snapshotId, second.snapshotId), 2L))
        assertFalse(verifier.recordVerifiedSnapshotHistory(listOf(second.snapshotId), 2L))
    }

    private class TestHistoryAnchor : PortableDataSnapshotHistoryRecorder {
        private var ids: List<String>? = null
        private var generation: Long? = null
        override val anchorId: String = "a".repeat(64)

        override fun verifySnapshotHistory(snapshotIdsInGenerationOrder: List<String>, highestGeneration: Long): Boolean =
            ids == snapshotIdsInGenerationOrder && generation == highestGeneration

        override fun recordSnapshotHistory(snapshotIdsInGenerationOrder: List<String>, highestGeneration: Long): Boolean {
            val old = ids
            val oldGeneration = generation
            if (old != null && (highestGeneration <= (oldGeneration ?: 0L) ||
                snapshotIdsInGenerationOrder.take(old.size) != old)) return false
            ids = snapshotIdsInGenerationOrder.toList()
            generation = highestGeneration
            return true
        }
    }

