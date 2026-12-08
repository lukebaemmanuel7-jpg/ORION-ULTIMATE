package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.MemoryDomain
import com.orion.assistant.core.MemorySearchRequest
import com.orion.assistant.core.OrionMemoryRelation
import com.orion.assistant.core.UniversalMemoryCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionUniversalMemoryIntegrationTest {
    @Test
    fun explicitLegacyWriteIsVisibleThroughUniversalCoreAndSurvivesReload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-universal-memory-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val journal = File(directory, "facts.enc")
        val legacy = File(directory, "facts.tsv")

        try {
            val firstRepository = AndroidEncryptedOrionMemoryRepository(
                encryptedJournal = journal,
                legacyPlainJournal = legacy,
                legacySimpleMemoryJournal = null
            )
            val written = firstRepository.remember(
                subject = "Utilisateur",
                predicate = "langue_preferee",
                value = "français",
                content = "ORION doit répondre en français.",
                source = "conversation:user-explicit",
                confidence = 0.95,
                tags = setOf("langue", "préférence")
            )
            assertEquals(OrionMemoryRelation.NEW, written.relation)

            val coordinator = UniversalMemoryCoordinator(firstRepository) { true }
            val hits = coordinator.search(MemorySearchRequest("français", limit = 5))
            assertEquals(1, hits.size)
            assertEquals(MemoryDomain.PERSONAL, hits.single().domain)
            assertEquals("langue_preferee", hits.single().category)
            assertEquals("ORION doit répondre en français.", hits.single().content)
            assertTrue(hits.single().tags.contains("legacy-value:français"))
            assertNotNull(coordinator.repositoryRecordForTest(written.storedFact.id))

            val encryptedBytes = journal.readBytes()
            assertFalse(String(encryptedBytes, Charsets.ISO_8859_1)
                .contains("ORION doit répondre en français."))

            val restoredRepository = AndroidEncryptedOrionMemoryRepository(
                encryptedJournal = journal,
                legacyPlainJournal = legacy,
                legacySimpleMemoryJournal = null
            )
            val restoredCoordinator = UniversalMemoryCoordinator(restoredRepository) { true }
            val restored = restoredCoordinator.search(MemorySearchRequest("français", limit = 5))
            assertEquals(1, restored.size)
            assertEquals(written.storedFact.id, restored.single().id)
            assertEquals(1L, restoredCoordinator.count(MemoryDomain.PERSONAL))
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun UniversalMemoryCoordinator.repositoryRecordForTest(id: String) =
        getRecordForTest(id)

    private fun UniversalMemoryCoordinator.getRecordForTest(id: String) =
        search(MemorySearchRequest(id, limit = 1)).firstOrNull()
}
