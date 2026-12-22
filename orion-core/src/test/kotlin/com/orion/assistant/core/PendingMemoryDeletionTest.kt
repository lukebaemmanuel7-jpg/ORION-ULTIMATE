package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

class PendingMemoryDeletionTest {
    @Test fun requiresExactOneShotConfirmation() {
        val pending = PendingMemoryDeletion()
        pending.request("ancien numéro", nowEpochMillis = 1_000L)
        assertNull(pending.confirm("oui", nowEpochMillis = 2_000L))
        assertEquals("ancien numéro", pending.confirm("CONFIRMER LA SUPPRESSION", nowEpochMillis = 2_000L))
        assertNull(pending.confirm("CONFIRMER LA SUPPRESSION", nowEpochMillis = 2_001L))
    }

    @Test fun expiresAndCanBeCancelled() {
        val pending = PendingMemoryDeletion(ttlMillis = 30_000L)
        pending.request("ancien numéro", nowEpochMillis = 1_000L)
        assertNull(pending.confirm("confirmer la suppression", nowEpochMillis = 32_000L))
        pending.request("adresse", nowEpochMillis = 40_000L)
        assertTrue(pending.cancel())
        assertNull(pending.confirm("confirmer la suppression", nowEpochMillis = 41_000L))
    }
}
