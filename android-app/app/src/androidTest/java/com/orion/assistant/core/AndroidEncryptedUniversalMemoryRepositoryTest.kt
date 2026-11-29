package com.orion.assistant.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedUniversalMemoryRepositoryTest {
    @Test fun encryptedRecordsSurviveRepositoryRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val marker = "orion-secret-" + UUID.randomUUID().toString()
        val repository = AndroidEncryptedUniversalMemoryRepository(context)
        val coordinator = UniversalMemoryCoordinator(repository) { true }
        val stored = coordinator.remember(MemoryWriteRequest(
            domain = MemoryDomain.KNOWLEDGE,
            category = "instrumentation",
            subject = marker,
            content = "private payload " + marker,
            source = "instrumentation-test",
            nowEpochMillis = System.currentTimeMillis()
        )) as MemoryWriteResult.Stored
        assertNotNull(repository.get(stored.record.id))
        repository.close()

        val reopened = AndroidEncryptedUniversalMemoryRepository(context)
        assertEquals(stored.record, reopened.get(stored.record.id))
        assertTrue(reopened.delete(stored.record.id))
        reopened.close()
    }

    @Test fun sqliteFileDoesNotContainCleartextRecordContent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val marker = "cleartext-probe-" + UUID.randomUUID().toString()
        val repository = AndroidEncryptedUniversalMemoryRepository(context)
        val coordinator = UniversalMemoryCoordinator(repository) { true }
        val stored = coordinator.remember(MemoryWriteRequest(
            domain = MemoryDomain.KNOWLEDGE,
            category = "instrumentation",
            subject = marker,
            content = marker + " should remain encrypted",
            nowEpochMillis = System.currentTimeMillis()
        )) as MemoryWriteResult.Stored
        repository.close()

        val db = File(context.filesDir, "data/memory/android-universal-memory.db")
        assertTrue(db.isFile)
        val raw = db.readBytes().toString(Charsets.ISO_8859_1)
        assertTrue("Cleartext subject leaked into SQLite file", !raw.contains(marker))
        val reopened = AndroidEncryptedUniversalMemoryRepository(context)
        assertTrue(reopened.delete(stored.record.id))
        reopened.close()
    }
}
