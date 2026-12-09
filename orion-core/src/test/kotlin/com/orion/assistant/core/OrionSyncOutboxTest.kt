package com.orion.assistant.core

import java.security.KeyPairGenerator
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
        var failRemove: Boolean = false
        private val rows = linkedMapOf<String, OrionSyncOutboxPayload>()
        override fun put(payload: OrionSyncOutboxPayload): Boolean {
            val old = rows[payload.entryId]
            if (old != null) return old.batchDigest == payload.batchDigest && old.envelopeSha256 == payload.envelopeSha256 &&
                old.envelope.contentEquals(payload.envelope)
            rows[payload.entryId] = payload.detachedCopy()
            return true
        }
        override fun get(entryId: String) = rows[entryId]?.detachedCopy()
        override fun remove(entryId: String): Boolean {
            if (failRemove) return false
            return rows.remove(entryId) != null
        }
        override fun listIds() = rows.keys.toSet()
    }

    @Test
    fun persistsExactBytesBeforeJournalAndCleansOnlyAfterVerifiedAck() {
        val envelope = "immutable-wire-envelope".toByteArray()
        val digest = "d".repeat(64)
        val journal = OrionSyncJournal(MemoryJournalStore())
        val payloads = MemoryPayloadStore()
        val outbox = OrionSyncOutbox(journal, payloads)
        val entry = OrionSyncJournalEntry(
            id = "batch-0123456789abcdef0123456789abcdef",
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

        val expectation = OrionSyncAckExpectation(
            sessionId = "session-000000001",
            sequence = 7L,
            batchId = entry.id,
            batchDigest = digest,
            domain = "KNOWLEDGE"
        )
        assertEquals(OrionSyncJournalResult.OK, outbox.enqueue(entry, envelope, expectation))
        assertEquals(expectation, outbox.expectationForDelivery(entry.id))
        envelope[0] = 0
        assertContentEquals("immutable-wire-envelope".toByteArray(),
            outbox.loadForDelivery(entry.id)!!.envelope)
        assertEquals(OrionSyncJournalResult.OK, outbox.prepareForDelivery(entry.id, 110))
        assertEquals(OrionSyncJournalResult.OK, outbox.prepareForDelivery(entry.id, 111))
        val keyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(java.security.spec.ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val signingKeyId = MessageDigest.getInstance("SHA-256").digest(keyPair.public.encoded)
            .joinToString("") { "%02x".format(it) }
        val peer = OrionFederatedDevice(
            deviceId = entry.peerDeviceId,
            displayName = "Peer",
            signingKeyId = signingKeyId,
            signingPublicKey = keyPair.public.encoded,
            protocolVersion = 1
        )
        val verifier = OrionSyncAckVerifier { _, _, _, _ -> true }
        payloads.failRemove = true
        assertEquals(OrionSyncJournalResult.STORE_ERROR, outbox.verifyAndAcknowledge(
            "signed-ack-fixture".toByteArray(), peer, "android-local-0001",
            expectation, verifier, 120
        ))
        assertEquals(OrionSyncJournalState.ACKNOWLEDGED, journal.snapshot().single().state)
        payloads.failRemove = false
        assertEquals(OrionSyncJournalResult.OK, outbox.verifyAndAcknowledge(
            "signed-ack-fixture".toByteArray(), peer, "android-local-0001",
            expectation, verifier, 121
        ))
        assertTrue(journal.snapshot().isEmpty())
        assertTrue(payloads.listIds().isEmpty())
    }
}
