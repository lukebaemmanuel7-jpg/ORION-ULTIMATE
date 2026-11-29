package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortableDataSnapshotObjectGcPlannerTest {
    private val now = 2_000_000_000_000L
    private fun item(id: String, age: Long, size: Long = 10L, referenced: Boolean = false, pinned: Boolean = false) =
        PortableDataSnapshotObjectCandidate(id.repeat(64), size, now - age, referenced, pinned)

    @Test fun onlyOldUnreferencedUnpinnedObjectsAreEligible() {
        val plan = PortableDataSnapshotObjectGcPlanner.plan(listOf(
            item("a", 10_000L), item("b", 10_000L, referenced = true),
            item("c", 10_000L, pinned = true), item("d", 1_000L)
        ), now, minimumAgeMillis = 5_000L)
        assertNotNull(plan)
        assertEquals(listOf("a".repeat(64)), plan.eligibleObjectIds)
        assertEquals(
            PortableDataSnapshotObjectRetentionReason.OLD_UNREFERENCED_OBJECT,
            plan.decisions.first { it.sha256 == "a".repeat(64) }.reason
        )
        assertEquals(
            PortableDataSnapshotObjectRetentionReason.EXPLICITLY_PINNED,
            plan.decisions.first { it.sha256 == "c".repeat(64) }.reason
        )
        assertFalse(plan.performedDeletion)
    }

    @Test fun enforcesAggregateEligibleByteBudget() {
        val plan = PortableDataSnapshotObjectGcPlanner.plan(
            listOf(item("a", 10_000L, 8L), item("b", 10_000L, 8L)),
            now, minimumAgeMillis = 1L, maxEligibleBytes = 10L
        )
        assertNotNull(plan)
        assertEquals(8L, plan.eligibleBytes)
        assertEquals(1, plan.eligibleObjectIds.size)
    }

    @Test fun rejectsDuplicateIdsAndInvalidMetadata() {
        assertNull(PortableDataSnapshotObjectGcPlanner.plan(
            listOf(item("a", 10L), item("a", 20L)), now
        ))
        assertNull(PortableDataSnapshotObjectGcPlanner.plan(
            listOf(PortableDataSnapshotObjectCandidate("x", 1L, now, false)), now
        ))
    }

    @Test fun futureAndUnknownTimestampsAreNeverEligible() {
        val plan = PortableDataSnapshotObjectGcPlanner.plan(listOf(
            PortableDataSnapshotObjectCandidate("a".repeat(64), 1L, now + 1L, false),
            PortableDataSnapshotObjectCandidate("b".repeat(64), 1L, null, false)
        ), now, minimumAgeMillis = 0L)
        assertNotNull(plan)
        assertTrue(plan.eligibleObjectIds.isEmpty())
    }

    @Test fun outputOrderingIsDeterministic() {
        val plan = PortableDataSnapshotObjectGcPlanner.plan(
            listOf(item("f", 100L), item("a", 100L)), now, minimumAgeMillis = 1L
        )
        assertNotNull(plan)
        assertEquals(listOf("a".repeat(64), "f".repeat(64)), plan.decisions.map { it.sha256 })
    }
}
