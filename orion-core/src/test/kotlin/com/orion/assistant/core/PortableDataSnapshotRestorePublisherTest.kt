package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableDataSnapshotRestorePublisherTest {
    private fun withRoot(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("orion-snapshot-publisher-test")
        try { block(root) } finally {
            Files.walk(root).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun createSnapshot(root: Path): PortableDataVersionManifest {
        val file = root.resolve("data/memory/profile.json")
        Files.createDirectories(file.parent)
        Files.writeString(file, "snapshot value")
        return PortableDataSnapshotStore(root).createSnapshot(1_800_000_000_000L).manifest!!
    }

    private fun testVerifier(manifest: PortableDataVersionManifest) = object : PortableDataSnapshotManifestTrustVerifier {
        override val trustDomainId = "a".repeat(64)
        override fun verify(snapshotId: String, canonicalManifestBytes: ByteArray): Boolean =
            PortableDataVersionManifestCodec.decode(canonicalManifestBytes)?.snapshotId == snapshotId &&
                snapshotId == manifest.snapshotId
        override fun verifyHistory(snapshotIdsInGenerationOrder: List<String>, highestGeneration: Long): Boolean =
            snapshotIdsInGenerationOrder == listOf(manifest.snapshotId) && highestGeneration == manifest.generation
    }

    private fun fingerprint(value: String): PortableDataExpectedFile {
        val bytes = value.toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        return PortableDataExpectedFile(bytes.size.toLong(), hash)
    }

    @Test fun filesystemStoreRecoveryDoesNotDeleteAnActiveRestoreBatch() = withRoot { root ->
        val manifest = createSnapshot(root)
        Files.delete(root.resolve("data/memory/profile.json"))
        val plan = PortableDataSnapshotRestorePlanner.plan(manifest, true, emptyMap())
        val batch = PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(plan)
        try {
            // The import store performs startup recovery when constructed. An active
            // restore batch must not be classified as an abandoned import session.
            PortableDataFileSystemStore(root)
            assertTrue(Files.exists(batch.stagedFiles.single().stagedPath))
            val result = PortableDataSnapshotRestorePublisher(root).publish(plan, batch)
            assertEquals(PortableDataSnapshotRestorePublishStatus.PUBLISHED, result.status)
            assertEquals("snapshot value", Files.readString(root.resolve("data/memory/profile.json")))
        } finally { batch.close() }
    }

    @Test fun publishesCreateThroughJournaledFilesystemStore() = withRoot { root ->
        val manifest = createSnapshot(root)
        Files.delete(root.resolve("data/memory/profile.json"))
        val plan = PortableDataSnapshotRestorePlanner.plan(manifest, true, emptyMap())
        val batch = PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(plan)
        try {
            val result = PortableDataSnapshotRestorePublisher(root).publish(plan, batch)
            assertEquals(PortableDataSnapshotRestorePublishStatus.PUBLISHED, result.status)
            assertEquals(1, result.filesPublished)
            assertEquals("snapshot value", Files.readString(root.resolve("data/memory/profile.json")))
        } finally { batch.close() }
    }

    @Test fun replacesOnlyWhenExactLiveCompareAndSwapStillMatches() = withRoot { root ->
        val manifest = createSnapshot(root)
        val target = root.resolve("data/memory/profile.json")
        Files.writeString(target, "old value")
        val current = mapOf("data/memory/profile.json" to fingerprint("old value"))
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest, true, current,
            conflictPolicy = PortableDataSnapshotRestoreConflictPolicy.REPLACE_EXISTING
        )
        val batch = PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(plan)
        try {
            val result = PortableDataSnapshotRestorePublisher(root).publish(plan, batch)
            assertEquals(PortableDataSnapshotRestorePublishStatus.PUBLISHED, result.status)
            assertEquals("snapshot value", Files.readString(target))
        } finally { batch.close() }
    }

    @Test fun rejectsStaleLiveFingerprintAndPreservesNewerLiveBytes() = withRoot { root ->
        val manifest = createSnapshot(root)
        val target = root.resolve("data/memory/profile.json")
        Files.writeString(target, "old value")
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest, true,
            mapOf("data/memory/profile.json" to fingerprint("old value")),
            conflictPolicy = PortableDataSnapshotRestoreConflictPolicy.REPLACE_EXISTING
        )
        val batch = PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(plan)
        try {
            Files.writeString(target, "newer concurrent value")
            val result = PortableDataSnapshotRestorePublisher(root).publish(plan, batch)
            assertEquals(PortableDataSnapshotRestorePublishStatus.STALE_LIVE_STATE, result.status)
            assertEquals("newer concurrent value", Files.readString(target))
        } finally { batch.close() }
    }

    @Test fun rejectsForgedCreatePreconditionBeforeOpeningTransaction() = withRoot { root ->
        val manifest = createSnapshot(root)
        Files.delete(root.resolve("data/memory/profile.json"))
        val validPlan = PortableDataSnapshotRestorePlanner.plan(manifest, true, emptyMap())
        val batch = PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(validPlan)
        val forgedPlan = validPlan.copy(
            operations = validPlan.operations.map {
                it.copy(expectedLiveState = PortableDataSnapshotLiveState.PRESENT)
            }
        )
        try {
            val result = PortableDataSnapshotRestorePublisher(root).publish(forgedPlan, batch)
            assertEquals(PortableDataSnapshotRestorePublishStatus.REJECTED_PLAN, result.status)
            assertFalse(Files.exists(root.resolve("data/memory/profile.json")))
            assertTrue(Files.exists(batch.stagedFiles.single().stagedPath))
        } finally { batch.close() }
    }

    @Test fun rejectsPayloadOutsideTheBatchOwnedStagingDirectory() = withRoot { root ->
        val manifest = createSnapshot(root)
        Files.delete(root.resolve("data/memory/profile.json"))
        val plan = PortableDataSnapshotRestorePlanner.plan(manifest, true, emptyMap())
        val batchRoot = Files.createTempDirectory(root.resolve(".orion-staging"), "forged-batch-")
        val externalPayload = root.resolve("outside-payload.bin")
        Files.writeString(externalPayload, "snapshot value")
        val forged = PortableDataSnapshotRestoreBatch(
            manifest.snapshotId,
            manifest.generation,
            "a".repeat(64),
            listOf(PortableDataSnapshotStagedFile(
                "data/memory/profile.json",
                Files.size(externalPayload),
                fingerprint("snapshot value").sha256,
                externalPayload
            )),
            batchRoot
        )
        try {
            val result = PortableDataSnapshotRestorePublisher(root).publish(plan, forged)
            assertEquals(PortableDataSnapshotRestorePublishStatus.STAGED_CONTENT_INVALID, result.status)
            assertFalse(Files.exists(root.resolve("data/memory/profile.json")))
            assertTrue(Files.exists(externalPayload))
        } finally {
            forged.close()
            Files.deleteIfExists(externalPayload)
        }
    }

    @Test fun rejectsTamperedStagedPayloadBeforePublication() = withRoot { root ->
        val manifest = createSnapshot(root)
        Files.delete(root.resolve("data/memory/profile.json"))
        val plan = PortableDataSnapshotRestorePlanner.plan(manifest, true, emptyMap())
        val batch = PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(plan)
        try {
            Files.writeString(batch.stagedFiles.single().stagedPath, "tampered")
            val result = PortableDataSnapshotRestorePublisher(root).publish(plan, batch)
            assertEquals(PortableDataSnapshotRestorePublishStatus.STAGED_CONTENT_INVALID, result.status)
            assertFalse(Files.exists(root.resolve("data/memory/profile.json")))
        } finally { batch.close() }
    }

    @Test fun rollsBackJournaledReplacementWhenPublicationFailsMidTransaction() = withRoot { root ->
        val manifest = createSnapshot(root)
        val target = root.resolve("data/memory/profile.json")
        Files.writeString(target, "original value")
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest, true,
            mapOf("data/memory/profile.json" to fingerprint("original value")),
            conflictPolicy = PortableDataSnapshotRestoreConflictPolicy.REPLACE_EXISTING
        )
        val batch = PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(plan)
        try {
            val failingStore = PortableDataFileSystemStore(
                root,
                PortableDataFaultInjector { point ->
                    if (point == PortableDataFaultPoint.AFTER_PAYLOAD_PUBLISHED) {
                        throw IllegalStateException("injected publication failure")
                    }
                }
            )
            val result = PortableDataSnapshotRestorePublisher(root, failingStore).publish(plan, batch)
            assertEquals(PortableDataSnapshotRestorePublishStatus.PUBLICATION_FAILED, result.status)
            assertEquals("original value", Files.readString(target))
            // Publisher does not own the caller's restore batch.
            assertTrue(Files.exists(batch.stagedFiles.single().stagedPath))
        } finally { batch.close() }
    }
}
