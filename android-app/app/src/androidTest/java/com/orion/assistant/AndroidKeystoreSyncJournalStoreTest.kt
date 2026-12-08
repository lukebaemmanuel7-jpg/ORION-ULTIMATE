package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreSyncJournalStore
import com.orion.assistant.core.OrionSyncJournal
import com.orion.assistant.core.OrionSyncJournalEntry
import com.orion.assistant.core.OrionSyncJournalState
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreSyncJournalStoreTest {
    @Test
    fun journalPersistsEncryptedStateAcrossStoreInstances() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "batch-" + UUID.randomUUID().toString().replace("-", "")
        val digest = "a".repeat(64)
        val entry = OrionSyncJournalEntry(
            id = id,
            peerDeviceId = "android-peer-0001",
            batchIndex = 0,
            batchDigest = digest,
            itemIds = listOf("memory-0001"),
            state = OrionSyncJournalState.PENDING,
            attempts = 0,
            createdAtEpochSeconds = 100,
            updatedAtEpochSeconds = 100,
            nextAttemptAtEpochSeconds = 100
        )

        val first = OrionSyncJournal(AndroidKeystoreSyncJournalStore(context))
        assertEquals(com.orion.assistant.core.OrionSyncJournalResult.OK, first.enqueue(entry))
        assertEquals(com.orion.assistant.core.OrionSyncJournalResult.OK, first.markInFlight(id, 110))

        val file = File(context.noBackupFilesDir, "orion-sync-journal.enc")
        assertTrue(file.isFile)
        val raw = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(raw.contains(id))
        assertFalse(raw.contains(digest))

        val restored = OrionSyncJournal(AndroidKeystoreSyncJournalStore(context))
        assertEquals(OrionSyncJournalState.IN_FLIGHT, restored.snapshot().single { it.id == id }.state)
        assertEquals(
            com.orion.assistant.core.OrionSyncJournalResult.OK,
            restored.acknowledge(id, entry.peerDeviceId, digest, 120)
        )
        assertEquals(com.orion.assistant.core.OrionSyncJournalResult.OK, restored.removeAcknowledged(id))
    }
}
