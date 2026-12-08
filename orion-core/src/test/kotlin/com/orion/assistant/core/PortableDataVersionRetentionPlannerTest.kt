package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableDataVersionRetentionPlannerTest {
    private fun record(n: Int, bytes: Long = 10, pinned: Boolean = false) =
        PortableDataVersionRecord(n.toString(16).padStart(32, '0'), n.toLong(), 1_800_000_000_000L + n, bytes, pinned)

    @Test fun keepsPinnedAndNewestAndOnlyProposesOldSnapshots() {
        val result = PortableDataVersionRetentionPlanner.plan(
            snapshots = (1..8).map { record(it, pinned = it == 2) },
            maxSnapshots = 4,
            maxRetainedBytes = 100,
            keepLatest = 2
        )
        assertEquals(PortableDataRetentionStatus.READY, result.status)
        assertTrue(result.retainedSnapshotIds.contains(record(2).snapshotId))
        assertTrue(result.retainedSnapshotIds.contains(record(8).snapshotId))
        assertTrue(result.retainedSnapshotIds.contains(record(7).snapshotId))
        assertEquals(4, result.retainedSnapshotIds.size)
        assertEquals(4, result.pruneCandidates.size)
        assertFalse(result.performedDeletion)
    }

    @Test fun neverProposesPinnedSnapshotsForPruning() {
        val result = PortableDataVersionRetentionPlanner.plan(
            (1..5).map { record(it, pinned = it == 1 || it == 3) },
            maxSnapshots = 3, maxRetainedBytes = 100, keepLatest = 1
        )
        assertEquals(PortableDataRetentionStatus.READY, result.status)
        assertFalse(result.pruneCandidates.contains(record(1).snapshotId))
        assertFalse(result.pruneCandidates.contains(record(3).snapshotId))
    }

    @Test fun reportsPinnedBudgetOrCountWithoutDeletionCandidates() {
        val overBudget = PortableDataVersionRetentionPlanner.plan(
            listOf(record(1, 60, true), record(2, 60, true)),
            maxSnapshots = 5, maxRetainedBytes = 100
        )
        assertEquals(PortableDataRetentionStatus.PINNED_BUDGET_EXCEEDED, overBudget.status)
        assertTrue(overBudget.pruneCandidates.isEmpty())
        val overCount = PortableDataVersionRetentionPlanner.plan(
            listOf(record(1, pinned = true), record(2, pinned = true), record(3, pinned = true)),
            maxSnapshots = 2
        )
        assertEquals(PortableDataRetentionStatus.PINNED_LIMIT_EXCEEDED, overCount.status)
        assertTrue(overCount.pruneCandidates.isEmpty())
    }

    @Test fun rejectsDuplicateOrInvalidSnapshotMetadata() {
        val duplicate = record(1)
        val result = PortableDataVersionRetentionPlanner.plan(listOf(duplicate, duplicate))
        assertEquals(PortableDataRetentionStatus.INVALID_SNAPSHOT_SET, result.status)
        assertEquals(PortableDataRetentionStatus.INVALID_POLICY,
            PortableDataVersionRetentionPlanner.plan(emptyList(), maxSnapshots = 0).status)
    }
}
