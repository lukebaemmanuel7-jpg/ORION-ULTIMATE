package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OrionSyncJournalTest {
    private class MemoryStore : OrionSyncJournalStore {
        val values = linkedMapOf<String, OrionSyncJournalEntry>()
        var failLoad = false
        override fun loadAll(): List<OrionSyncJournalEntry> {
            check(!failLoad)
            return values.values.toList()
        }
        override fun put(entry: OrionSyncJournalEntry): Boolean {
            values[entry.id] = entry
            return true
        }
        override fun remove(id: String): Boolean = values.remove(id) != null
    }

    private fun entry() = OrionSyncJournalEntry(
        id = "batch-0001", peerDeviceId = "device-0001", batchIndex = 0,
        batchDigest = "a".repeat(64), itemIds = listOf("memory-1", "memory-2"),
        state = OrionSyncJournalState.PENDING, attempts = 0,
        createdAtEpochSeconds = 100, updatedAtEpochSeconds = 100,
        nextAttemptAtEpochSeconds = 100
    )

    @Test fun enqueueIsIdempotentAndPersisted() {
        val store = MemoryStore()
        val journal = OrionSyncJournal(store)
        assertEquals(OrionSyncJournalResult.OK, journal.enqueue(entry()))
        assertEquals(OrionSyncJournalResult.OK, journal.enqueue(entry()))
        assertEquals(1, store.values.size)
        assertEquals(OrionSyncJournalState.PENDING, OrionSyncJournal(store).snapshot().single().state)
    }

    @Test fun acknowledgementRequiresInflightExactPeerAndDigest() {
        val journal = OrionSyncJournal(MemoryStore())
        journal.enqueue(entry())
        assertEquals(OrionSyncJournalResult.CONFLICT,
            journal.acknowledge("batch-0001", "device-0002", "a".repeat(64), 110))
        journal.markInFlight("batch-0001", 110)
        assertEquals(OrionSyncJournalResult.CONFLICT,
            journal.acknowledge("batch-0001", "device-0001", "b".repeat(64), 120))
        assertEquals(OrionSyncJournalResult.OK,
            journal.acknowledge("batch-0001", "device-0001", "a".repeat(64), 120))
        assertEquals(OrionSyncJournalState.ACKNOWLEDGED, journal.snapshot().single().state)
    }

    @Test fun retryIsBoundedAndEventuallyFails() {
        val journal = OrionSyncJournal(MemoryStore(), maxAttempts = 2)
        journal.enqueue(entry())
        journal.markInFlight("batch-0001", 110)
        assertEquals(OrionSyncJournalResult.OK,
            journal.scheduleRetry("batch-0001", 120, 130, "NETWORK_TIMEOUT"))
        assertEquals(OrionSyncJournalState.PENDING, journal.snapshot().single().state)
        journal.markInFlight("batch-0001", 130)
        assertEquals(OrionSyncJournalResult.OK,
            journal.scheduleRetry("batch-0001", 140, 150, "NETWORK_TIMEOUT"))
        assertEquals(OrionSyncJournalState.FAILED, journal.snapshot().single().state)
    }

    @Test fun restoreFailureDoesNotSilentlyCreateAnEmptyJournal() {
        val store = MemoryStore().apply { failLoad = true }
        assertFailsWith<IllegalStateException> { OrionSyncJournal(store) }
    }
}
