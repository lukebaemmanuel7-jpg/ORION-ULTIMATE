package com.orion.assistant.core

import android.content.ContentValues
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class AndroidEncryptedOrionSyncJournalStoreTest {
    private fun entry(id: String) = OrionSyncJournalEntry(
        id = id,
        peerDeviceId = "peer-" + UUID.randomUUID().toString().replace("-", ""),
        batchIndex = 0,
        batchDigest = "a".repeat(64),
        itemIds = listOf("memory-001", "document-001"),
        state = OrionSyncJournalState.PENDING,
        attempts = 0,
        createdAtEpochSeconds = 100,
        updatedAtEpochSeconds = 100,
        nextAttemptAtEpochSeconds = 100
    )

    @Test fun encryptedRowsSurviveStoreRecreationAndCanBeRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "batch-" + UUID.randomUUID().toString().replace("-", "")
        val first = AndroidEncryptedOrionSyncJournalStore(context)
        try {
            val original = entry(id)
            assertTrue(first.put(original))
            assertEquals(original, first.loadAll().single { it.id == id })
        } finally {
            first.close()
        }
        val restored = AndroidEncryptedOrionSyncJournalStore(context)
        try {
            assertEquals(OrionSyncJournalState.PENDING,
                restored.loadAll().single { it.id == id }.state)
            assertTrue(restored.remove(id))
            assertFalse(restored.loadAll().any { it.id == id })
        } finally {
            restored.close()
        }
    }

    @Test fun ciphertextIsNotStoredAsPlaintextEntry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "batch-" + UUID.randomUUID().toString().replace("-", "")
        val store = AndroidEncryptedOrionSyncJournalStore(context)
        try {
            val original = entry(id)
            assertTrue(store.put(original))
            val db = context.getDatabasePath("orion-sync-journal.db")
            val sqlite = android.database.sqlite.SQLiteDatabase.openDatabase(
                db.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY
            )
            try {
                sqlite.rawQuery(
                    "SELECT payload_cipher FROM sync_journal WHERE entry_id = ?", arrayOf(id)
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    val cipher = cursor.getBlob(0)
                    assertFalse(String(cipher, Charsets.UTF_8).contains(original.peerDeviceId))
                    assertFalse(String(cipher, Charsets.UTF_8).contains(original.batchDigest))
                }
            } finally {
                sqlite.close()
            }
        } finally {
            store.remove(id)
            store.close()
        }
    }

    @Test fun damagedCiphertextFailsClosed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "batch-" + UUID.randomUUID().toString().replace("-", "")
        val store = AndroidEncryptedOrionSyncJournalStore(context)
        try {
            assertTrue(store.put(entry(id)))
            val db = context.getDatabasePath("orion-sync-journal.db")
            val sqlite = android.database.sqlite.SQLiteDatabase.openDatabase(
                db.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
            )
            try {
                val values = ContentValues().apply { put("payload_cipher", byteArrayOf(1, 2, 3, 4)) }
                assertEquals(1, sqlite.update("sync_journal", values, "entry_id = ?", arrayOf(id)))
            } finally {
                sqlite.close()
            }
            assertFalse(runCatching { store.loadAll() }.isSuccess)
        } finally {
            store.close()
        }
    }
}
