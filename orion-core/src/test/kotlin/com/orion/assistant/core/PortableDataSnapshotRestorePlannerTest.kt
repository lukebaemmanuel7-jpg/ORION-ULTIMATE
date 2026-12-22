package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableDataSnapshotRestorePlannerTest {
    private val hashA = "a".repeat(64)
    private val hashB = "b".repeat(64)
    private fun manifest(files: Map<String, PortableDataExpectedFile>) =
        PortableDataVersionManifest("1".repeat(32), 3L, 1_800_000_000_000L, null, files)

    @Test fun plansMissingFilesAsCreatesWithAbsentPreconditions() {
        val source = PortableDataExpectedFile(12L, hashA)
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest(mapOf("data/memory/a.json" to source)), true, emptyMap()
        )
        assertEquals(PortableDataSnapshotRestoreStatus.READY, plan.status)
        assertEquals(PortableDataSnapshotRestoreAction.CREATE, plan.operations.single().action)
        assertEquals(PortableDataSnapshotLiveState.ABSENT, plan.operations.single().expectedLiveState)
        assertEquals(12L, plan.bytesToWrite)
    }

    @Test fun identicalLiveFilesAreKeptWithoutWriting() {
        val source = PortableDataExpectedFile(12L, hashA)
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest(mapOf("data/memory/a.json" to source)), true,
            mapOf("data/memory/a.json" to source)
        )
        assertEquals(PortableDataSnapshotRestoreAction.KEEP_IDENTICAL, plan.operations.single().action)
        assertEquals(0L, plan.bytesToWrite)
        assertEquals(12L, plan.bytesAlreadyPresent)
    }

    @Test fun differentLiveFilesConflictByDefault() {
        val source = PortableDataExpectedFile(12L, hashA)
        val live = PortableDataExpectedFile(13L, hashB)
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest(mapOf("data/memory/a.json" to source)), true,
            mapOf("data/memory/a.json" to live)
        )
        assertEquals(PortableDataSnapshotRestoreStatus.CONFLICTS_PRESENT, plan.status)
        assertFalse(plan.canExecute)
        assertEquals(listOf("data/memory/a.json"), plan.conflictPaths)
    }

    @Test fun explicitReplaceCarriesExactLiveCompareAndSwapState() {
        val source = PortableDataExpectedFile(12L, hashA)
        val live = PortableDataExpectedFile(13L, hashB)
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest(mapOf("data/memory/a.json" to source)), true,
            mapOf("data/memory/a.json" to live),
            conflictPolicy = PortableDataSnapshotRestoreConflictPolicy.REPLACE_EXISTING
        )
        val operation = plan.operations.single()
        assertEquals(PortableDataSnapshotRestoreStatus.READY, plan.status)
        assertEquals(PortableDataSnapshotRestoreAction.REPLACE, operation.action)
        assertEquals(PortableDataSnapshotLiveState.PRESENT, operation.expectedLiveState)
        assertEquals(live, operation.expectedLiveFile)
        assertEquals(12L, plan.bytesToWrite)
    }

    @Test fun selectiveRestoreRejectsPathsOutsideSnapshot() {
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest(mapOf("data/memory/a.json" to PortableDataExpectedFile(1L, hashA))),
            true, emptyMap(), setOf("data/memory/missing.json")
        )
        assertEquals(PortableDataSnapshotRestoreStatus.INVALID_SELECTION, plan.status)
    }

    @Test fun unverifiedSnapshotCannotProduceExecutablePlan() {
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest(mapOf("data/memory/a.json" to PortableDataExpectedFile(1L, hashA))),
            false, emptyMap()
        )
        assertEquals(PortableDataSnapshotRestoreStatus.SNAPSHOT_NOT_VERIFIED, plan.status)
        assertFalse(plan.canExecute)
    }

    @Test fun invalidCurrentIndexFailsClosed() {
        val plan = PortableDataSnapshotRestorePlanner.plan(
            manifest(mapOf("data/memory/a.json" to PortableDataExpectedFile(1L, hashA))),
            true, mapOf("../outside" to PortableDataExpectedFile(1L, hashA))
        )
        assertEquals(PortableDataSnapshotRestoreStatus.INVALID_CURRENT_INDEX, plan.status)
    }

    @Test fun planOrderingIsDeterministic() {
        val files = mapOf(
            "data/memory/z.json" to PortableDataExpectedFile(2L, hashB),
            "data/memory/a.json" to PortableDataExpectedFile(1L, hashA)
        )
        val plan = PortableDataSnapshotRestorePlanner.plan(manifest(files), true, emptyMap())
        assertEquals(listOf("data/memory/a.json", "data/memory/z.json"), plan.operations.map { it.targetPath })
    }
}
