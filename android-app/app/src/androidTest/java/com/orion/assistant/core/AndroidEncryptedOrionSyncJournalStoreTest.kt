package com.orion.assistant.core

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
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

    private fun databaseFile(): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // The adapter deliberately stores its database below filesDir/data/sync.
        return File(context.filesDir, "data/sync/orion-sync-journal.db")
    }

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
            val sqlite = SQLiteDatabase.openDatabase(
                databaseFile().absolutePath, null, SQLiteDatabase.OPEN_READONLY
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

    @Test fun damagedCiphertextFailsClosedAndTestDataIsRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "batch-" + UUID.randomUUID().toString().replace("-", "")
        val writer = AndroidEncryptedOrionSyncJournalStore(context)
        try {
            assertTrue(writer.put(entry(id)))
        } finally {
            writer.close()
        }

        try {
            val sqlite = SQLiteDatabase.openDatabase(
                databaseFile().absolutePath, null, SQLiteDatabase.OPEN_READWRITE
            )
            try {
                val values = ContentValues().apply { put("payload_cipher", byteArrayOf(1, 2, 3, 4)) }
                assertEquals(1, sqlite.update("sync_journal", values, "entry_id = ?", arrayOf(id)))
            } finally {
                sqlite.close()
            }

            val reader = AndroidEncryptedOrionSyncJournalStore(context)
            try {
                assertFalse(runCatching { reader.loadAll() }.isSuccess)
            } finally {
                reader.close()
            }
        } finally {
            // A corrupt row must not poison the shared instrumentation database
            // and make unrelated tests order-dependent.
            val db = databaseFile()
            if (db.exists()) {
                val cleanup = SQLiteDatabase.openDatabase(
                    db.absolutePath, null, SQLiteDatabase.OPEN_READWRITE
                )
                try {
                    cleanup.delete("sync_journal", "entry_id = ?", arrayOf(id))
                } finally {
                    cleanup.close()
                }
            }
        }
    }
}
