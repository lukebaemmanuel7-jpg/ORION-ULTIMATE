package com.orion.assistant.core

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileOrionSyncJournalStoreTest {
    private fun entry(id: String = "batch-0001") = OrionSyncJournalEntry(
        id = id, peerDeviceId = "device-0001", batchIndex = 0,
        batchDigest = "a".repeat(64), itemIds = listOf("memory-1", "memory-2"),
        state = OrionSyncJournalState.PENDING, attempts = 0,
        createdAtEpochSeconds = 100, updatedAtEpochSeconds = 100,
        nextAttemptAtEpochSeconds = 100
    )

    @Test fun survivesStoreRecreationAndStateTransitions() {
        val root = Files.createTempDirectory("orion-sync-store")
        try {
            val store = FileOrionSyncJournalStore(root)
            val journal = OrionSyncJournal(store)
            assertEquals(OrionSyncJournalResult.OK, journal.enqueue(entry()))
            assertEquals(OrionSyncJournalResult.OK, journal.markInFlight("batch-0001", 110))
            val restored = OrionSyncJournal(FileOrionSyncJournalStore(root))
            assertEquals(OrionSyncJournalState.IN_FLIGHT, restored.snapshot().single().state)
            assertEquals(OrionSyncJournalResult.OK,
                restored.acknowledge("batch-0001", "device-0001", "a".repeat(64), 120))
            assertEquals(OrionSyncJournalResult.OK, restored.removeAcknowledged("batch-0001"))
            assertTrue(FileOrionSyncJournalStore(root).loadAll().isEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun checksumCorruptionFailsClosed() {
        val root = Files.createTempDirectory("orion-sync-corrupt")
        try {
            val store = FileOrionSyncJournalStore(root)
            assertTrue(store.put(entry()))
            val file = root.resolve("sync-journal.bin")
            val bytes = Files.readAllBytes(file)
            bytes[bytes.lastIndex - 1] = (bytes[bytes.lastIndex - 1].toInt() xor 0x40).toByte()
            Files.write(file, bytes)
            assertFalse(runCatching { store.loadAll() }.isSuccess)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun duplicateEnqueueRemainsIdempotentAfterRestart() {
        val root = Files.createTempDirectory("orion-sync-idempotent")
        try {
            val first = OrionSyncJournal(FileOrionSyncJournalStore(root))
            assertEquals(OrionSyncJournalResult.OK, first.enqueue(entry()))
            val second = OrionSyncJournal(FileOrionSyncJournalStore(root))
            assertEquals(OrionSyncJournalResult.OK, second.enqueue(entry()))
            assertEquals(1, second.snapshot().size)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun supportsBatchLimitConfiguredAboveDefault() {
        val root = Files.createTempDirectory("orion-sync-large-batch")
        try {
            val configuredEntry = entry().copy(itemIds = (1..65).map { "memory-$it" })
            val journal = OrionSyncJournal(
                FileOrionSyncJournalStore(root),
                maxItemsPerBatch = 100
            )
            assertEquals(OrionSyncJournalResult.OK, journal.enqueue(configuredEntry))
            val restored = OrionSyncJournal(
                FileOrionSyncJournalStore(root),
                maxItemsPerBatch = 100
            )
            assertEquals(65, restored.snapshot().single().itemIds.size)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun rejectsSymbolicLinkJournalFile() {
        val root = Files.createTempDirectory("orion-sync-link")
        val outside = Files.createTempFile("orion-sync-outside", ".bin")
        try {
            Files.createSymbolicLink(root.resolve("sync-journal.bin"), outside)
            assertFalse(runCatching { FileOrionSyncJournalStore(root).loadAll() }.isSuccess)
        } finally {
            root.toFile().deleteRecursively()
            Files.deleteIfExists(outside)
        }
    }
}
