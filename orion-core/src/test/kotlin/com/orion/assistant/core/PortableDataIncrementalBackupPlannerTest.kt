package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortableDataIncrementalBackupPlannerTest {
    private val hashA = "a".repeat(64)
    private val hashB = "b".repeat(64)
    private val unchanged = "data/memory/profile.json"
    private val changed = "data/knowledge/fact.bin"
    private val removed = "data/documents/old.pdf"
    private val added = "data/conversations/new.json"

    private fun baseline() = PortableDataVersionManifest(
        snapshotId = "1".repeat(32),
        generation = 3,
        createdAtEpochMillis = 1_800_000_000_000L,
        parentSnapshotId = null,
        files = mapOf(
            unchanged to PortableDataExpectedFile(10, hashA),
            changed to PortableDataExpectedFile(20, hashA),
            removed to PortableDataExpectedFile(30, hashB)
        )
    )

    @Test fun plansOnlyNewAndChangedBytesAndReusesUnchangedFiles() {
        val current = mapOf(
            unchanged to PortableDataExpectedFile(10, hashA),
            changed to PortableDataExpectedFile(25, hashB),
            added to PortableDataExpectedFile(5, hashA)
        )
        val plan = PortableDataIncrementalBackupPlanner.plan(current, baseline())
        assertEquals(PortableDataIncrementalBackupStatus.READY, plan.status)
        assertEquals(30L, plan.bytesToCopy)
        assertEquals(10L, plan.bytesReusable)
        assertEquals(1, plan.removedFileCount)
        assertEquals(
            listOf(
                PortableDataBackupAction.COPY_NEW,
                PortableDataBackupAction.RECORD_REMOVAL,
                PortableDataBackupAction.COPY_CHANGED,
                PortableDataBackupAction.REUSE_PREVIOUS_VERSION
            ),
            plan.items.map { it.action }
        )
        assertEquals("1".repeat(32), plan.items.single {
            it.action == PortableDataBackupAction.REUSE_PREVIOUS_VERSION
        }.sourceSnapshotId)
    }

    @Test fun noBaselineProducesFullSnapshotCopyPlan() {
        val current = mapOf(
            unchanged to PortableDataExpectedFile(10, hashA),
            added to PortableDataExpectedFile(5, hashB)
        )
        val plan = PortableDataIncrementalBackupPlanner.plan(current)
        assertEquals(PortableDataIncrementalBackupStatus.READY, plan.status)
        assertEquals(15L, plan.bytesToCopy)
        assertEquals(0L, plan.bytesReusable)
        assertEquals(2, plan.items.size)
        assertTrue(plan.items.all { it.action == PortableDataBackupAction.COPY_NEW })
        assertNull(plan.baseSnapshotId)
    }

    @Test fun rejectsInvalidCurrentIndexAndInvalidPreviousManifest() {
        val invalidCurrent = PortableDataIncrementalBackupPlanner.plan(
            mapOf("../escape" to PortableDataExpectedFile(1, hashA)), baseline()
        )
        assertEquals(PortableDataIncrementalBackupStatus.INVALID_CURRENT_INDEX, invalidCurrent.status)
        val invalidBaseline = baseline().copy(snapshotId = "bad")
        val invalidPrior = PortableDataIncrementalBackupPlanner.plan(emptyMap(), invalidBaseline)
        assertEquals(PortableDataIncrementalBackupStatus.INVALID_BASELINE, invalidPrior.status)
    }

    @Test fun enforcesEntryCountAndSnapshotBudget() {
        val tooLarge = PortableDataIncrementalBackupPlanner.plan(
            mapOf(unchanged to PortableDataExpectedFile(10, hashA)),
            maxSnapshotBytes = 5
        )
        assertEquals(PortableDataIncrementalBackupStatus.DATA_BUDGET_EXCEEDED, tooLarge.status)
        val tooMany = (0..4096).associate { "data/memory/file$it" to PortableDataExpectedFile(0, hashA) }
        assertEquals(
            PortableDataIncrementalBackupStatus.TOO_MANY_ENTRIES,
            PortableDataIncrementalBackupPlanner.plan(tooMany).status
        )
    }

    @Test fun planIsDeterministicAndNeverClaimsToHaveCopiedOrDeleted() {
        val current = mapOf(
            unchanged to PortableDataExpectedFile(10, hashA),
            added to PortableDataExpectedFile(5, hashB)
        )
        val first = PortableDataIncrementalBackupPlanner.plan(current, baseline())
        val second = PortableDataIncrementalBackupPlanner.plan(current.toSortedMap(), baseline())
        assertEquals(first, second)
        assertFalse(first.items.any { it.action == PortableDataBackupAction.RECORD_REMOVAL } &&
            first.removedFileCount == 0)
        assertTrue(first.reasons.any { it.contains("No bytes were copied") })
    }
}
