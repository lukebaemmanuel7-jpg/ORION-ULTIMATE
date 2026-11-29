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

    private fun fingerprint(value: String): PortableDataExpectedFile {
        val bytes = value.toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        return PortableDataExpectedFile(bytes.size.toLong(), hash)
    }

    @Test fun publishesCreateThroughJournaledFilesystemStore() = withRoot { root ->
        val manifest = createSnapshot(root)
        Files.delete(root.resolve("data/memory/profile.json"))
        val plan = PortableDataSnapshotRestorePlanner.plan(manifest, true, emptyMap())
        val batch = PortableDataSnapshotRestoreStaging(root).stage(plan)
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
        val batch = PortableDataSnapshotRestoreStaging(root).stage(plan)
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
        val batch = PortableDataSnapshotRestoreStaging(root).stage(plan)
        try {
            Files.writeString(target, "newer concurrent value")
            val result = PortableDataSnapshotRestorePublisher(root).publish(plan, batch)
            assertEquals(PortableDataSnapshotRestorePublishStatus.STALE_LIVE_STATE, result.status)
            assertEquals("newer concurrent value", Files.readString(target))
        } finally { batch.close() }
    }

    @Test fun rejectsTamperedStagedPayloadBeforePublication() = withRoot { root ->
        val manifest = createSnapshot(root)
        Files.delete(root.resolve("data/memory/profile.json"))
        val plan = PortableDataSnapshotRestorePlanner.plan(manifest, true, emptyMap())
        val batch = PortableDataSnapshotRestoreStaging(root).stage(plan)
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
        val batch = PortableDataSnapshotRestoreStaging(root).stage(plan)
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
            assertTrue(Files.list(root.resolve(".orion-staging")).use { sessions ->
                sessions.noneMatch { it.fileName.toString().startsWith("snapshot-restore-") }
            })
        } finally { batch.close() }
    }
}
