package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PortableDataSnapshotPinStoreTest {
    private fun withRoot(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("orion-snapshot-pins-test")
        try { block(root) } finally {
            Files.walk(root).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun createSnapshot(root: Path): PortableDataVersionManifest {
        val data = root.resolve("data/memory")
        Files.createDirectories(data)
        Files.writeString(data.resolve("profile.json"), "pin me")
        return assertNotNull(PortableDataSnapshotStore(root)
            .createSnapshot(1_800_000_000_000L).manifest)
    }

    @Test fun pinPersistsAcrossStoreInstancesAndIsIdempotent() = withRoot { root ->
        val snapshot = createSnapshot(root)
        val first = PortableDataSnapshotPinStore(root)
        assertTrue(first.pin(snapshot.snapshotId))
        assertFalse(first.pin(snapshot.snapshotId))
        assertEquals(listOf(snapshot.snapshotId), PortableDataSnapshotPinStore(root).listPinned())
    }

    @Test fun unpinRemovesOnlyExistingPin() = withRoot { root ->
        val snapshot = createSnapshot(root)
        val pins = PortableDataSnapshotPinStore(root)
        assertTrue(pins.pin(snapshot.snapshotId))
        assertTrue(pins.unpin(snapshot.snapshotId))
        assertFalse(pins.unpin(snapshot.snapshotId))
        assertTrue(pins.listPinned().isEmpty())
    }

    @Test fun refusesToPinSnapshotWithCorruptObject() = withRoot { root ->
        val snapshot = createSnapshot(root)
        val hash = snapshot.files.getValue("data/memory/profile.json").sha256
        Files.writeString(root.resolve(".orion-snapshots/objects/$hash.blob"), "altered")
        assertFailsWith<IllegalArgumentException> {
            PortableDataSnapshotPinStore(root).pin(snapshot.snapshotId)
        }
    }

    @Test fun malformedPinRegistryBlocksReadsAndMutations() = withRoot { root ->
        createSnapshot(root)
        Files.writeString(root.resolve(".orion-snapshots/pins.orion"), "not a pin registry")
        assertFailsWith<IllegalStateException> { PortableDataSnapshotPinStore(root).listPinned() }
    }

    @Test fun symbolicPinRegistryIsRejected() = withRoot { root ->
        createSnapshot(root)
        val external = Files.createTempFile("orion-pins-external", ".txt")
        try {
            Files.createSymbolicLink(root.resolve(".orion-snapshots/pins.orion"), external)
            assertFailsWith<IllegalArgumentException> {
                PortableDataSnapshotPinStore(root).listPinned()
            }
        } finally { Files.deleteIfExists(external) }
    }

    @Test fun retentionPlanningHonorsDurablePinsUnderOneRootLock() = withRoot { root ->
        val first = createSnapshot(root)
        val store = PortableDataSnapshotStore(root)
        val pins = PortableDataSnapshotPinStore(root)
        assertTrue(pins.pin(first.snapshotId))
        Files.writeString(root.resolve("data/memory/profile.json"), "second version")
        val second = assertNotNull(store.createSnapshot(1_800_000_001_000L).manifest)
        val plan = pins.planRetention(maxSnapshots = 1, keepLatest = 0)
        assertEquals(PortableDataRetentionStatus.READY, plan.status)
        assertEquals(listOf(first.snapshotId), plan.retainedSnapshotIds)
        assertEquals(listOf(second.snapshotId), plan.pruneCandidates)
        assertFalse(plan.performedDeletion)
    }

    @Test fun retentionPlanningFailsClosedWhenPinnedSnapshotIsMissing() = withRoot { root ->
        val first = createSnapshot(root)
        val pins = PortableDataSnapshotPinStore(root)
        assertTrue(pins.pin(first.snapshotId))
        Files.delete(root.resolve(".orion-snapshots/manifests/${first.snapshotId}.manifest"))
        assertFailsWith<IllegalArgumentException> { pins.planRetention() }
    }
}
