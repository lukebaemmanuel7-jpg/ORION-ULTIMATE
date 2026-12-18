package com.orion.assistant.core

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableDataSnapshotObjectInspectorTest {
    @Test fun reportsUnreferencedObjectWithoutDeletingIt() {
        val root = Files.createTempDirectory("orion-snapshot-inspect")
        val store = PortableDataSnapshotStore(root)
        Files.createDirectories(root.resolve("data/memory"))
        Files.writeString(root.resolve("data/memory/a.json"), "hello")
        val snapshot = store.createSnapshot(1_800_000_000_000L)
        assertTrue(snapshot.created)
        val orphan = root.resolve(".orion-snapshots/objects/${"f".repeat(64)}.blob")
        Files.writeString(orphan, "orphan")
        val report = PortableDataSnapshotObjectInspector(root).inspect()
        assertEquals(PortableDataSnapshotInspectionStatus.COMPLETE, report.status)
        assertTrue(report.issues.any { it.code == PortableDataSnapshotObjectIssueCode.UNREFERENCED_OBJECT })
        assertTrue(Files.exists(orphan))
    }

    @Test fun detectsMissingReferencedObject() {
        val root = Files.createTempDirectory("orion-snapshot-missing")
        val store = PortableDataSnapshotStore(root)
        Files.createDirectories(root.resolve("data/memory"))
        Files.writeString(root.resolve("data/memory/a.json"), "hello")
        assertTrue(store.createSnapshot(1_800_000_000_000L).created)
        Files.list(root.resolve(".orion-snapshots/objects")).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".blob") }.findFirst().orElseThrow().let {
                Files.delete(it)
            }
        }
        val report = PortableDataSnapshotObjectInspector(root).inspect()
        assertTrue(report.issues.any { it.code == PortableDataSnapshotObjectIssueCode.MISSING_OBJECT })
    }

    @Test fun reportsHashCorruption() {
        val root = Files.createTempDirectory("orion-snapshot-corrupt")
        val store = PortableDataSnapshotStore(root)
        Files.createDirectories(root.resolve("data/memory"))
        Files.writeString(root.resolve("data/memory/a.json"), "hello")
        assertTrue(store.createSnapshot(1_800_000_000_000L).created)
        Files.list(root.resolve(".orion-snapshots/objects")).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".blob") }.findFirst().orElseThrow().let {
                Files.writeString(it, "altered")
            }
        }
        val report = PortableDataSnapshotObjectInspector(root).inspect()
        assertTrue(report.issues.any { it.code == PortableDataSnapshotObjectIssueCode.CORRUPT_OBJECT })
    }

    @Test fun rejectsSymlinkedObjectDirectory() {
        val root = Files.createTempDirectory("orion-snapshot-symlink")
        Files.createDirectories(root.resolve(".orion-snapshots"))
        val outside = Files.createTempDirectory("orion-outside")
        runCatching { Files.createSymbolicLink(root.resolve(".orion-snapshots/objects"), outside) }
            .onFailure { return }
        Files.createDirectories(root.resolve(".orion-snapshots/manifests"))
        val report = PortableDataSnapshotObjectInspector(root).inspect()
        assertEquals(PortableDataSnapshotInspectionStatus.STORE_UNSAFE, report.status)
        assertFalse(report.complete)
    }

    @Test fun unreadableManifestMakesInspectionHistoryInvalid() {
        val root = Files.createTempDirectory("orion-snapshot-invalid-manifest")
        val store = PortableDataSnapshotStore(root)
        Files.createDirectories(root.resolve("data/memory"))
        Files.writeString(root.resolve("data/memory/a.json"), "hello")
        assertTrue(store.createSnapshot(1_800_000_000_000L).created)
        val manifest = Files.list(root.resolve(".orion-snapshots/manifests")).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".manifest") }.findFirst().orElseThrow()
        }
        Files.writeString(manifest, "not a valid manifest")
        val report = PortableDataSnapshotObjectInspector(root).inspect()
        assertEquals(PortableDataSnapshotInspectionStatus.HISTORY_INVALID, report.status)
        assertTrue(report.issues.any { it.code == PortableDataSnapshotObjectIssueCode.INVALID_MANIFEST })
        assertFalse(report.complete)
    }

    @Test fun enforcesObjectScanLimit() {
        val root = Files.createTempDirectory("orion-snapshot-limit")
        PortableDataSnapshotStore(root)
        val dir = root.resolve(".orion-snapshots/objects")
        repeat(3) { Files.writeString(dir.resolve("temp$it"), "x") }
        val report = PortableDataSnapshotObjectInspector(root).inspect(maxObjects = 2)
        assertEquals(PortableDataSnapshotInspectionStatus.SCAN_INCOMPLETE, report.status)
    }
}
