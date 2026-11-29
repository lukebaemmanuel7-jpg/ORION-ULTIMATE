package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UniversalMemoryMigrationPlannerTest {
    private fun record(id: String, fingerprint: String, subject: String = "Subject") = MemoryRecord(
        id = id, domain = MemoryDomain.KNOWLEDGE, category = "general",
        subject = subject, content = "Content", createdAtEpochMillis = 1,
        updatedAtEpochMillis = 1, importance = 50, fingerprint = fingerprint
    )

    @Test fun emptyTargetPlansAllValidRecordsForImport() {
        val source = listOf(record("a".repeat(32), "1".repeat(64)))
        val plan = UniversalMemoryMigrationPlanner.plan(source, emptyList())
        assertEquals(1, plan.importCount)
        assertEquals(0, plan.conflictCount)
    }

    @Test fun exactExistingRecordIsNotImportedAgain() {
        val value = record("a".repeat(32), "1".repeat(64))
        val plan = UniversalMemoryMigrationPlanner.plan(listOf(value), listOf(value))
        assertEquals(MemoryMigrationAction.ALREADY_PRESENT, plan.items.single().action)
    }

    @Test fun sameDomainFingerprintWithDifferentIdIsDeduplicated() {
        val source = record("a".repeat(32), "1".repeat(64))
        val target = record("b".repeat(32), "1".repeat(64))
        val plan = UniversalMemoryMigrationPlanner.plan(listOf(source), listOf(target))
        assertEquals(MemoryMigrationAction.ALREADY_PRESENT, plan.items.single().action)
        assertEquals(target.id, plan.items.single().targetId)
    }

    @Test fun sameIdWithDifferentContentIsConflict() {
        val source = record("a".repeat(32), "1".repeat(64), "Source")
        val target = record("a".repeat(32), "2".repeat(64), "Target")
        val plan = UniversalMemoryMigrationPlanner.plan(listOf(source), listOf(target))
        assertEquals(MemoryMigrationAction.CONFLICT, plan.items.single().action)
    }

    @Test fun sourceDuplicatesAreReportedAndNothingIsDeleted() {
        val value = record("a".repeat(32), "1".repeat(64))
        val plan = UniversalMemoryMigrationPlanner.plan(listOf(value, value), emptyList())
        assertEquals(1, plan.importCount)
        assertEquals(1, plan.conflictCount)
        assertTrue(plan.items.any { it.reason.contains("dupliqué") })
    }
}
