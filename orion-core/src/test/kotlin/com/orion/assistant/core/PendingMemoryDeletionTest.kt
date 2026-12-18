package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

class PendingMemoryDeletionTest {
    @Test fun requiresExactOneShotConfirmationBoundToImmutableIds() {
        val pending = PendingMemoryDeletion()
        val targets = mutableListOf("a".repeat(32), "b".repeat(32))
        pending.request(targets, nowEpochMillis = 1_000L)
        targets.clear()

        assertNull(pending.confirm("oui", nowEpochMillis = 2_000L))
        assertEquals(
            listOf("a".repeat(32), "b".repeat(32)),
            pending.confirm("CONFIRMER LA SUPPRESSION", nowEpochMillis = 2_000L)
        )
        assertNull(pending.confirm("CONFIRMER LA SUPPRESSION", nowEpochMillis = 2_001L))
    }

    @Test fun expiresAndCanBeCancelled() {
        val pending = PendingMemoryDeletion(ttlMillis = 30_000L)
        pending.request(listOf("a".repeat(32)), nowEpochMillis = 1_000L)
        assertNull(pending.confirm("confirmer la suppression", nowEpochMillis = 32_000L))
        pending.request(listOf("b".repeat(32)), nowEpochMillis = 40_000L)
        assertTrue(pending.cancel())
        assertNull(pending.confirm("confirmer la suppression", nowEpochMillis = 41_000L))
    }

    @Test fun rejectsAmbiguousOrInvalidTargetsBeforeCreatingPendingConfirmation() {
        val pending = PendingMemoryDeletion()
        try {
            pending.request(emptyList(), nowEpochMillis = 1_000L)
            fail("Empty target list must be rejected.")
        } catch (_: IllegalArgumentException) {
            assertFalse(pending.isPending(nowEpochMillis = 1_001L))
        }
        try {
            pending.request(listOf("not-an-id"), nowEpochMillis = 1_000L)
            fail("Non-canonical target ID must be rejected.")
        } catch (_: IllegalArgumentException) {
            assertFalse(pending.isPending(nowEpochMillis = 1_001L))
        }
    }
}
