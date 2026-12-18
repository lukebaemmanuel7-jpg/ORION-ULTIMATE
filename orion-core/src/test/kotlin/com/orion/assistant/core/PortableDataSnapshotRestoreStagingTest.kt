package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class PortableDataSnapshotRestoreStagingTest {
    private fun withRoot(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("orion-snapshot-restore-test")
        try { block(root) } finally {
            Files.walk(root).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun snapshot(root: Path, content: String = "trusted snapshot"): PortableDataVersionManifest {
        val data = root.resolve("data/memory")
        Files.createDirectories(data)
        Files.writeString(data.resolve("profile.json"), content)
        return assertNotNull(PortableDataSnapshotStore(root)
            .createSnapshot(1_800_000_000_000L).manifest)
    }

    private fun testVerifier(manifest: PortableDataVersionManifest) = object : PortableDataSnapshotManifestTrustVerifier {
        override val trustDomainId = "a".repeat(64)
        override fun verify(snapshotId: String, canonicalManifestBytes: ByteArray): Boolean =
            PortableDataVersionManifestCodec.decode(canonicalManifestBytes)?.snapshotId == snapshotId &&
                snapshotId == manifest.snapshotId
        override fun verifyHistory(snapshotIdsInGenerationOrder: List<String>, highestGeneration: Long): Boolean =
            snapshotIdsInGenerationOrder == listOf(manifest.snapshotId) && highestGeneration == manifest.generation
    }

    private fun plan(manifest: PortableDataVersionManifest) =
        PortableDataSnapshotRestorePlanner.plan(manifest, true, emptyMap())

    @Test fun refusesRestoreWhenIndependentTrustVerifierIsAbsent() = withRoot { root ->
        val manifest = snapshot(root)
        assertFailsWith<IllegalArgumentException> {
            PortableDataSnapshotRestoreStaging(root).stage(plan(manifest))
        }
    }

    @Test fun stagesVerifiedSnapshotBytesWithoutChangingLiveData() = withRoot { root ->
        val manifest = snapshot(root)
        Files.writeString(root.resolve("data/memory/profile.json"), "live version")
        val batch = PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(plan(manifest))
        try {
            val staged = batch.stagedFiles.single()
            assertEquals("data/memory/profile.json", staged.targetPath)
            assertEquals("trusted snapshot", Files.readString(staged.stagedPath))
            assertTrue(batch.ownsStagedFile(staged))
            assertFalse(batch.ownsStagedFile(staged.copy(targetPath = "data/memory/forged.json")))
            assertEquals("live version", Files.readString(root.resolve("data/memory/profile.json")))
            assertEquals(manifest.snapshotId, batch.snapshotId)
        } finally { batch.close() }
        assertFalse(Files.exists(batch.stagedFiles.single().stagedPath))
    }

    @Test fun rejectsCorruptedSnapshotObjectBeforeReturningAnyBatch() = withRoot { root ->
        val manifest = snapshot(root)
        val expected = manifest.files.getValue("data/memory/profile.json")
        Files.writeString(root.resolve(".orion-snapshots/objects/${expected.sha256}.blob"), "tampered")
        assertFailsWith<IllegalArgumentException> {
            PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(plan(manifest))
        }
    }

    @Test fun rejectsPlanWhoseSnapshotGenerationNoLongerMatchesStore() = withRoot { root ->
        val manifest = snapshot(root)
        val invalid = plan(manifest).copy(generation = manifest.generation + 1L)
        assertFailsWith<IllegalArgumentException> {
            PortableDataSnapshotRestoreStaging(root).stage(invalid)
        }
    }

    @Test fun keepIdenticalOnlyPlanProducesEmptyStagingBatch() = withRoot { root ->
        val manifest = snapshot(root)
        val current = manifest.files
        val keepPlan = PortableDataSnapshotRestorePlanner.plan(manifest, true, current)
        val batch = PortableDataSnapshotRestoreStaging(root, testVerifier(manifest)).stage(keepPlan)
        try { assertTrue(batch.stagedFiles.isEmpty()) } finally { batch.close() }
    }

    @Test fun refusesPlansWithUnresolvedConflicts() = withRoot { root ->
        val manifest = snapshot(root)
        val current = mapOf("data/memory/profile.json" to PortableDataExpectedFile(3L, "f".repeat(64)))
        val conflict = PortableDataSnapshotRestorePlanner.plan(manifest, true, current)
        assertFailsWith<IllegalArgumentException> {
            PortableDataSnapshotRestoreStaging(root).stage(conflict)
        }
    }
}
