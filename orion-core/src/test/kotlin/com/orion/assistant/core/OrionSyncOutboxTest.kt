package com.orion.assistant.core

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OrionSyncOutboxTest {
    private class MemoryJournalStore : OrionSyncJournalStore {
        private val rows = linkedMapOf<String, OrionSyncJournalEntry>()
        override fun loadAll() = rows.values.toList()
        override fun put(entry: OrionSyncJournalEntry): Boolean {
            rows[entry.id] = entry
            return true
        }
        override fun remove(id: String) = rows.remove(id) != null
    }

    private class MemoryPayloadStore : OrionSyncOutboxPayloadStore {
        private val rows = linkedMapOf<String, OrionSyncOutboxPayload>()
        override fun put(payload: OrionSyncOutboxPayload): Boolean {
            val old = rows[payload.entryId]
            if (old != null) return old.sha256 == payload.sha256 &&
                old.envelope.contentEquals(payload.envelope)
            rows[payload.entryId] = payload.detachedCopy()
            return true
        }
        override fun get(entryId: String) = rows[entryId]?.detachedCopy()
        override fun remove(entryId: String) = rows.remove(entryId) != null
        override fun listIds() = rows.keys.toSet()
    }

    @Test
    fun persistsExactBytesBeforeJournalAndCleansOnlyAfterVerifiedAck() {
        val envelope = "immutable-wire-envelope".toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(envelope)
            .joinToString("") { "%02x".format(it) }
        val journal = OrionSyncJournal(MemoryJournalStore())
        val payloads = MemoryPayloadStore()
        val outbox = OrionSyncOutbox(journal, payloads)
        val entry = OrionSyncJournalEntry(
            id = "batch-0001",
            peerDeviceId = "device-0001",
            batchIndex = 0,
            batchDigest = digest,
            itemIds = listOf("memory-0001"),
            state = OrionSyncJournalState.PENDING,
            attempts = 0,
            createdAtEpochSeconds = 100,
            updatedAtEpochSeconds = 100,
            nextAttemptAtEpochSeconds = 100
        )

        assertEquals(OrionSyncJournalResult.OK, outbox.enqueue(entry, envelope))
        envelope[0] = 0
        assertContentEquals("immutable-wire-envelope".toByteArray(),
            outbox.loadForDelivery(entry.id)!!.envelope)
        assertEquals(OrionSyncJournalResult.OK, outbox.markInFlight(entry.id, 110))
        assertEquals(OrionSyncJournalResult.OK,
            outbox.acknowledgeVerified(entry.id, entry.peerDeviceId, digest, 120))
        assertTrue(journal.snapshot().isEmpty())
        assertTrue(payloads.listIds().isEmpty())
    }
}
