package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PortableDataSnapshotStoreTest {
    private fun withRoot(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("orion-snapshot-test")
        try { block(root) } finally {
            Files.walk(root).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun writeData(root: Path, name: String, text: String) {
        val directory = root.resolve("data/memory")
        Files.createDirectories(directory)
        Files.writeString(directory.resolve(name), text)
    }

    @Test fun createsImmutableSnapshotAndVerifiesAllObjects() = withRoot { root ->
        writeData(root, "profile.json", """{"name":"ORION"}""")
        writeData(root, "preferences.json", """{"language":"fr"}""")
        val store = PortableDataSnapshotStore(root)
        val result = store.createSnapshot(1_800_000_000_000L)
        assertEquals(PortableDataSnapshotStatus.CREATED, result.status)
        val manifest = assertNotNull(result.manifest)
        assertEquals(1L, manifest.generation)
        assertEquals(2, manifest.files.size)
        val fullPlan = assertNotNull(result.incrementalPlan)
        assertEquals(null, fullPlan.baseSnapshotId)
        assertEquals(manifest.files.values.sumOf { it.sizeBytes }, fullPlan.bytesToCopy)
        assertEquals(0L, fullPlan.bytesReusable)
        assertTrue(fullPlan.items.all { it.action == PortableDataBackupAction.COPY_NEW })
        assertTrue(store.verifySnapshot(manifest.snapshotId))
        assertEquals(listOf(manifest.snapshotId), store.listSnapshots()?.map { it.snapshotId })
    }

    @Test fun secondSnapshotReusesUnchangedContentAndLinksParent() = withRoot { root ->
        writeData(root, "a.json", "same")
        writeData(root, "b.json", "old")
        val store = PortableDataSnapshotStore(root)
        val first = assertNotNull(store.createSnapshot(1_800_000_000_000L).manifest)
        writeData(root, "b.json", "new")
        val secondResult = store.createSnapshot(1_800_000_001_000L)
        val second = assertNotNull(secondResult.manifest)
        assertEquals(first.snapshotId, second.parentSnapshotId)
        assertEquals(2L, second.generation)
        assertEquals(1, secondResult.objectCountReused)
        assertEquals(1, secondResult.objectCountCreated)
        val incremental = assertNotNull(secondResult.incrementalPlan)
        assertEquals(first.snapshotId, incremental.baseSnapshotId)
        assertEquals(4L, incremental.bytesReusable)
        assertEquals(3L, incremental.bytesToCopy)
        assertEquals(0, incremental.removedFileCount)
        assertTrue(incremental.items.any { it.action == PortableDataBackupAction.REUSE_PREVIOUS_VERSION })
        assertTrue(incremental.items.any { it.action == PortableDataBackupAction.COPY_CHANGED })
        assertTrue(store.verifySnapshot(first.snapshotId))
        assertTrue(store.verifySnapshot(second.snapshotId))
    }

    @Test fun corruptedContentAddressedObjectFailsVerificationClosed() = withRoot { root ->
        writeData(root, "profile.json", "trusted")
        val store = PortableDataSnapshotStore(root)
        val manifest = assertNotNull(store.createSnapshot(1_800_000_000_000L).manifest)
        val hash = manifest.files.getValue("data/memory/profile.json").sha256
        Files.writeString(root.resolve(".orion-snapshots/objects/$hash.blob"), "tampered")
        assertFalse(store.verifySnapshot(manifest.snapshotId))
    }

    @Test fun refusesSymbolicLinksInPortableDataTree() = withRoot { root ->
        writeData(root, "profile.json", "safe")
        val external = Files.createTempFile("orion-outside", ".txt")
        try {
            Files.createSymbolicLink(root.resolve("data/memory/linked.txt"), external)
            val result = PortableDataSnapshotStore(root).createSnapshot(1_800_000_000_000L)
            assertEquals(PortableDataSnapshotStatus.INVALID_DATA_TREE, result.status)
            assertTrue(result.manifest == null)
        } finally {
            Files.deleteIfExists(external)
        }
    }

    @Test fun refusesToExtendHistoryWhenManifestIsMalformed() = withRoot { root ->
        writeData(root, "profile.json", "safe")
        val store = PortableDataSnapshotStore(root)
        val first = assertNotNull(store.createSnapshot(1_800_000_000_000L).manifest)
        Files.writeString(
            root.resolve(".orion-snapshots/manifests/${first.snapshotId}.manifest"),
            "corrupt"
        )
        val next = store.createSnapshot(1_800_000_001_000L)
        assertEquals(PortableDataSnapshotStatus.SNAPSHOT_HISTORY_INVALID, next.status)
        assertFalse(store.verifySnapshot(first.snapshotId))
    }

    @Test fun removedPathIsRecordedWithoutDeletingPriorSnapshotObjects() = withRoot { root ->
        writeData(root, "keep.json", "keep")
        writeData(root, "remove.json", "remove")
        val store = PortableDataSnapshotStore(root)
        val first = assertNotNull(store.createSnapshot(1_800_000_000_000L).manifest)
        Files.delete(root.resolve("data/memory/remove.json"))

        val secondResult = store.createSnapshot(1_800_000_001_000L)
        val second = assertNotNull(secondResult.manifest)
        val plan = assertNotNull(secondResult.incrementalPlan)
        assertEquals(1, plan.removedFileCount)
        assertTrue(plan.items.any {
            it.path == "data/memory/remove.json" && it.action == PortableDataBackupAction.RECORD_REMOVAL
        })
        assertFalse(second.files.containsKey("data/memory/remove.json"))
        assertTrue(store.verifySnapshot(first.snapshotId))
        assertTrue(store.verifySnapshot(second.snapshotId))
    }

    @Test fun corruptPreviousObjectBlocksNewIncrementalSnapshot() = withRoot { root ->
        writeData(root, "profile.json", "trusted")
        val store = PortableDataSnapshotStore(root)
        val first = assertNotNull(store.createSnapshot(1_800_000_000_000L).manifest)
        val hash = first.files.getValue("data/memory/profile.json").sha256
        Files.writeString(root.resolve(".orion-snapshots/objects/$hash.blob"), "tampered")
        writeData(root, "profile.json", "new content")

        val next = store.createSnapshot(1_800_000_001_000L)
        assertEquals(PortableDataSnapshotStatus.OBJECT_STORE_CORRUPT, next.status)
        assertEquals(1, assertNotNull(store.listSnapshots()).size)
    }


    @Test fun excludesPrivateVaultAndInternalMetadataFromGenericSnapshots() = withRoot { root ->
        writeData(root, "profile.json", "safe")
        Files.createDirectories(root.resolve("data/vault"))
        Files.writeString(root.resolve("data/vault/private.bin"), "vault secret")
        Files.createDirectories(root.resolve("data/metadata"))
        Files.writeString(root.resolve("data/metadata/schema.json"), "internal metadata")
        val result = PortableDataSnapshotStore(root).createSnapshot(1_800_000_000_000L)
        assertEquals(PortableDataSnapshotStatus.CREATED, result.status)
        assertEquals(setOf("data/memory/profile.json"), assertNotNull(result.manifest).files.keys)
    }

    @Test fun refusesCredentialFilesInSecurityArea() = withRoot { root ->
        writeData(root, "profile.json", "safe")
        val security = root.resolve("data/security")
        Files.createDirectories(security)
        Files.writeString(security.resolve("bridge-auth.json"), "credential")
        val result = PortableDataSnapshotStore(root).createSnapshot(1_800_000_000_000L)
        assertEquals(PortableDataSnapshotStatus.INVALID_DATA_TREE, result.status)
        assertTrue(result.manifest == null)
    }

    @Test fun emptyDataDirectoryCanBeSnapshotted() = withRoot { root ->
        Files.createDirectories(root.resolve("data"))
        val result = PortableDataSnapshotStore(root).createSnapshot(1_800_000_000_000L)
        assertEquals(PortableDataSnapshotStatus.CREATED, result.status)
        assertEquals(0, assertNotNull(result.manifest).files.size)
    }
}
