package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.security.KeyPair
import java.security.KeyPairGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PortableDataSnapshotGcServiceTest {
    private fun withRoot(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("orion-snapshot-gc-test")
        try {
            block(root)
        } finally {
            Files.walk(root).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private data class TestTrust(
        val keyPair: KeyPair,
        val store: PortableDataSnapshotManifestSignatureStore
    )

    private fun trustStore(root: Path, expectedGeneration: Long? = null): TestTrust {
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val anchor = object : PortableDataSnapshotHistoryTrustAnchor {
            override val anchorId: String = "d".repeat(64)
            override fun verifySnapshotHistory(snapshotIdsInGenerationOrder: List<String>, highestGeneration: Long): Boolean =
                expectedGeneration == null || highestGeneration == expectedGeneration
        }
        return TestTrust(pair, PortableDataSnapshotManifestSignatureStore(root, pair.public, anchor))
    }

    private fun signAllSnapshots(root: Path, trust: TestTrust) {
        Files.list(root.resolve(".orion-snapshots/manifests")).use { stream ->
            stream.toList().forEach { manifest ->
                val id = manifest.fileName.toString().removeSuffix(".manifest")
                assertTrue(trust.store.signSnapshot(id, trust.keyPair.private, trust.keyPair.public))
            }
        }
    }

    private fun createSnapshot(root: Path, value: String, timestamp: Long) {
        val data = root.resolve("data/memory")
        Files.createDirectories(data)
        Files.writeString(data.resolve("profile.json"), value)
        assertTrue(PortableDataSnapshotStore(root).createSnapshot(timestamp).created)
    }

    private fun addOrphan(root: Path, value: String, modified: Long): Path {
        val bytes = value.toByteArray()
        val hash = sha256(bytes)
        val path = root.resolve(".orion-snapshots/objects/$hash.blob")
        Files.write(path, bytes)
        Files.setLastModifiedTime(path, FileTime.fromMillis(modified))
        return path
    }

    @Test fun previewDoesNotDeleteAndExecutionRequiresExactConfirmation() = withRoot { root ->
        val now = System.currentTimeMillis() + 60L * 24 * 60 * 60 * 1000
        createSnapshot(root, "kept data", now - 10L * 24 * 60 * 60 * 1000)
        val orphan = addOrphan(root, "orphan payload", now - 30L * 24 * 60 * 60 * 1000)
        val trust = trustStore(root)
        signAllSnapshots(root, trust)
        val service = PortableDataSnapshotGcService(root, trust.store)
        val preview = service.preview(now)
        assertEquals(PortableDataSnapshotGcStatus.READY, preview.status)
        assertTrue(preview.eligibleObjectIds.contains(orphan.fileName.toString().removeSuffix(".blob")))
        assertTrue(Files.exists(orphan))

        val rejected = service.execute(preview, "incorrect", now)
        assertEquals(PortableDataSnapshotGcStatus.INVALID_CONFIRMATION, rejected.status)
        assertTrue(Files.exists(orphan))

        val cleaned = service.execute(preview, assertNotNull(preview.confirmationToken), now)
        assertEquals(PortableDataSnapshotGcStatus.CLEANED, cleaned.status)
        assertFalse(Files.exists(orphan))
        assertEquals("COMMITTED", service.listAuditRecords().single().outcome)
        assertTrue(Files.exists(root.resolve("data/memory/profile.json")))
        assertTrue(Files.list(root.resolve(".orion-snapshots/manifests")).use { it.count() } == 1L)
    }

    @Test fun changedSnapshotHistoryMakesPreviewStale() = withRoot { root ->
        val now = System.currentTimeMillis() + 60L * 24 * 60 * 60 * 1000
        createSnapshot(root, "initial", now - 20L * 24 * 60 * 60 * 1000)
        val orphan = addOrphan(root, "will become referenced", now - 30L * 24 * 60 * 60 * 1000)
        val trust = trustStore(root)
        signAllSnapshots(root, trust)
        val service = PortableDataSnapshotGcService(root, trust.store)
        val preview = service.preview(now)
        assertEquals(PortableDataSnapshotGcStatus.READY, preview.status)

        createSnapshot(root, "will become referenced", now - 10L * 24 * 60 * 60 * 1000)
        signAllSnapshots(root, trust)
        val result = service.execute(preview, assertNotNull(preview.confirmationToken), now)
        assertEquals(PortableDataSnapshotGcStatus.STALE_PREVIEW, result.status)
        assertTrue(Files.exists(orphan))
    }

    @Test fun contentAddressMismatchBlocksCleanup() = withRoot { root ->
        val now = System.currentTimeMillis() + 60L * 24 * 60 * 60 * 1000
        createSnapshot(root, "valid snapshot", now - 10L * 24 * 60 * 60 * 1000)
        val path = root.resolve(".orion-snapshots/objects/${"a".repeat(64)}.blob")
        Files.writeString(path, "not the content named by this hash")
        Files.setLastModifiedTime(path, FileTime.fromMillis(now - 30L * 24 * 60 * 60 * 1000))
        val trust = trustStore(root)
        signAllSnapshots(root, trust)
        val preview = PortableDataSnapshotGcService(root, trust.store).preview(now)
        assertEquals(PortableDataSnapshotGcStatus.INTEGRITY_FAILURE, preview.status)
        assertTrue(Files.exists(path))
    }

    @Test fun hashBudgetStopsBeforeCleanup() = withRoot { root ->
        val now = System.currentTimeMillis() + 60L * 24 * 60 * 60 * 1000
        createSnapshot(root, "valid snapshot", now - 10L * 24 * 60 * 60 * 1000)
        val orphan = addOrphan(root, "bounded hash payload", now - 30L * 24 * 60 * 60 * 1000)
        val trust = trustStore(root)
        signAllSnapshots(root, trust)
        val preview = PortableDataSnapshotGcService(root, trust.store).preview(now, maxHashBytes = 0L)
        assertEquals(PortableDataSnapshotGcStatus.SCAN_INCOMPLETE, preview.status)
        assertTrue(Files.exists(orphan))
    }

    @Test fun retentionPreviewHonorsPinsButNeverDeletesManifests() = withRoot { root ->
        val now = System.currentTimeMillis() + 60L * 24 * 60 * 60 * 1000
        createSnapshot(root, "version one", now - 20L * 24 * 60 * 60 * 1000)
        val firstManifest = Files.list(root.resolve(".orion-snapshots/manifests")).use {
            it.findFirst().orElseThrow()
        }
        val firstId = firstManifest.fileName.toString().removeSuffix(".manifest")
        assertTrue(PortableDataSnapshotPinStore(root).pin(firstId))
        createSnapshot(root, "version two", now - 10L * 24 * 60 * 60 * 1000)

        val trust = trustStore(root)
        signAllSnapshots(root, trust)
        val preview = PortableDataSnapshotGcService(root, trust.store).preview(
            now, maxSnapshots = 1, keepLatest = 0
        )
        assertNotNull(preview.snapshotRetention)
        assertEquals(PortableDataRetentionStatus.READY, preview.snapshotRetention.status)
        assertEquals(listOf(firstId), preview.snapshotRetention.retainedSnapshotIds)
        assertEquals(2L, Files.list(root.resolve(".orion-snapshots/manifests")).use { it.count() })
    }


    @Test fun signedHistoryRollbackIsRejectedByIndependentGenerationAnchor() = withRoot { root ->
        val now = System.currentTimeMillis() + 60L * 24 * 60 * 60 * 1000
        createSnapshot(root, "generation one", now - 20L * 24 * 60 * 60 * 1000)
        createSnapshot(root, "generation two", now - 10L * 24 * 60 * 60 * 1000)
        val trust = trustStore(root, expectedGeneration = 2L)
        signAllSnapshots(root, trust)
        val latestManifest = Files.list(root.resolve(".orion-snapshots/manifests")).use { stream ->
            stream.max(compareBy<Path> {
                PortableDataVersionManifestCodec.decode(Files.readAllBytes(it))!!.generation
            }).orElseThrow()
        }
        val latestId = latestManifest.fileName.toString().removeSuffix(".manifest")
        Files.delete(latestManifest)
        Files.delete(root.resolve(".orion-snapshots/signatures/$latestId.sig"))

        val preview = PortableDataSnapshotGcService(root, trust.store).preview(now)
        assertEquals(PortableDataSnapshotGcStatus.TRUST_REQUIRED, preview.status)
        assertEquals(null, preview.confirmationToken)
    }

    @Test fun unsignedManifestAllowsInventoryButBlocksDestructiveCleanup() = withRoot { root ->
        val now = System.currentTimeMillis() + 60L * 24 * 60 * 60 * 1000
        createSnapshot(root, "unsigned snapshot", now - 10L * 24 * 60 * 60 * 1000)
        val orphan = addOrphan(root, "unsigned history orphan", now - 30L * 24 * 60 * 60 * 1000)
        val preview = PortableDataSnapshotGcService(root).preview(now)
        assertEquals(PortableDataSnapshotGcStatus.TRUST_REQUIRED, preview.status)
        assertEquals(null, preview.confirmationToken)
        assertTrue(Files.exists(orphan))
    }

    @Test fun recoveryRollsBackAnInterruptedPreCommitMove() = withRoot { root ->
        val now = System.currentTimeMillis() + 60L * 24 * 60 * 60 * 1000
        createSnapshot(root, "stable snapshot", now - 10L * 24 * 60 * 60 * 1000)
        val original = addOrphan(root, "interrupted move", now - 30L * 24 * 60 * 60 * 1000)
        val bytes = Files.readAllBytes(original)
        val hash = sha256(bytes)
        val transactionId = "b".repeat(32)
        val transaction = root.resolve(".orion-snapshots/.gc-quarantine/$transactionId")
        val payload = transaction.resolve("objects")
        Files.createDirectories(payload)
        val quarantined = payload.resolve("$hash.blob")
        Files.move(original, quarantined)
        Files.writeString(transaction.resolve("journal.orion"),
            "ORION-SNAPSHOT-GC\\n1\\n$transactionId\\n1\\n$hash\\t${bytes.size}\\t$hash\\n")

        val recovered = PortableDataSnapshotGcService(root).recoverPendingTransactions()
        assertEquals(PortableDataSnapshotGcStatus.RECOVERY_COMPLETED, recovered.status)
        assertTrue(Files.exists(original))
        assertFalse(Files.exists(transaction))
        assertEquals("ROLLED_BACK", PortableDataSnapshotGcService(root).listAuditRecords().single().outcome)
    }

    @Test fun recoveryFinalizesAnAlreadyCommittedQuarantine() = withRoot { root ->
        val now = System.currentTimeMillis() + 60L * 24 * 60 * 60 * 1000
        createSnapshot(root, "stable snapshot", now - 10L * 24 * 60 * 60 * 1000)
        val original = addOrphan(root, "committed move", now - 30L * 24 * 60 * 60 * 1000)
        val bytes = Files.readAllBytes(original)
        val hash = sha256(bytes)
        val transactionId = "c".repeat(32)
        val transaction = root.resolve(".orion-snapshots/.gc-quarantine/$transactionId")
        val payload = transaction.resolve("objects")
        Files.createDirectories(payload)
        Files.move(original, payload.resolve("$hash.blob"))
        Files.writeString(transaction.resolve("journal.orion"),
            "ORION-SNAPSHOT-GC\\n1\\n$transactionId\\n1\\n$hash\\t${bytes.size}\\t$hash\\n")
        Files.writeString(transaction.resolve("COMMITTED"), "ORION-GC-COMMITTED\\n")

        val recovered = PortableDataSnapshotGcService(root).recoverPendingTransactions()
        assertEquals(PortableDataSnapshotGcStatus.RECOVERY_COMPLETED, recovered.status)
        assertFalse(Files.exists(original))
        assertFalse(Files.exists(transaction))
        assertEquals("COMMITTED", PortableDataSnapshotGcService(root).listAuditRecords().single().outcome)
    }

    @Test fun recoveryWithNoPendingTransactionIsSafeAndIdempotent() = withRoot { root ->
        createSnapshot(root, "stable", System.currentTimeMillis())
        val service = PortableDataSnapshotGcService(root)
        assertEquals(PortableDataSnapshotGcStatus.RECOVERY_COMPLETED,
            service.recoverPendingTransactions().status)
        assertEquals(PortableDataSnapshotGcStatus.RECOVERY_COMPLETED,
            service.recoverPendingTransactions().status)
    }
}
