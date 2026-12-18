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
            assertTrue(hits.single().tags.contains("préférence"))
            assertFalse(hits.single().tags.any { it.startsWith("legacy-value:") })
            assertNotNull(firstRepository.get(written.storedFact.id))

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

    @Test
    fun universalUpsertPreservesBlankSourceAndUserTagsAndRejectsForgedIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-universal-roundtrip-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val journal = File(directory, "facts.enc")
        try {
            val repository = AndroidEncryptedOrionMemoryRepository(
                encryptedJournal = journal,
                legacyPlainJournal = null,
                legacySimpleMemoryJournal = null
            )
            val coordinator = UniversalMemoryCoordinator(repository) { true }
            val stored = coordinator.remember(
                com.orion.assistant.core.MemoryWriteRequest(
                    domain = MemoryDomain.KNOWLEDGE, category = "science",
                    subject = "Solar system", content = "Two words",
                    source = "source-to-be-cleared", tags = setOf("alpha", "énergie"),
                    nowEpochMillis = 10
                )
            ) as com.orion.assistant.core.MemoryWriteResult.Stored
            val imported = stored.record.copy(source = "")
            assertTrue(repository.upsert(imported))
            val roundTrip = repository.get(imported.id)
            assertNotNull(roundTrip)
            assertEquals("", roundTrip!!.source)
            assertEquals(imported.tags, roundTrip.tags)
            assertEquals(imported.fingerprint, roundTrip.fingerprint)
            val forged = imported.copy(fingerprint = "a".repeat(64))
            assertTrue(runCatching { repository.upsert(forged) }.isFailure)
        } finally {
            directory.deleteRecursively()
        }
    }
    @Test
    fun portableCodecTransfersOnlyApprovedExplicitRecordsIntoKeystoreJournal() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-portable-memory-transfer-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val source = AndroidEncryptedOrionMemoryRepository(
            File(directory, "source.enc"), null, null
        )
        val destination = AndroidEncryptedOrionMemoryRepository(
            File(directory, "destination.enc"), null, null
        )
        try {
            val coordinator = UniversalMemoryCoordinator(source) { true }
            val stored = coordinator.remember(
                com.orion.assistant.core.MemoryWriteRequest(
                    domain = MemoryDomain.KNOWLEDGE, category = "science",
                    subject = "Solar system", content = "Two words",
                    source = "interop-test", tags = setOf("alpha", "énergie"),
                    nowEpochMillis = 10
                )
            ) as com.orion.assistant.core.MemoryWriteResult.Stored
            val payloads = source.exportPortableRecords(setOf(MemoryDomain.KNOWLEDGE))
            assertEquals(1, payloads.size)
            assertEquals("APPROVAL_REQUIRED", destination.importPortableRecords(
                payloads, setOf(MemoryDomain.KNOWLEDGE), false
            ).status)
            assertEquals(0L, destination.count())
            val imported = destination.importPortableRecords(
                payloads, setOf(MemoryDomain.KNOWLEDGE), true
            )
            assertEquals("APPLIED", imported.status)
            assertEquals(listOf(stored.record.id), imported.importedIds)
            assertEquals(stored.record, destination.get(stored.record.id))
            val repeated = destination.importPortableRecords(
                payloads, setOf(MemoryDomain.KNOWLEDGE), true
            )
            assertEquals("APPLIED", repeated.status)
            assertEquals(listOf(stored.record.id), repeated.identicalIds)
            assertTrue(runCatching { source.exportPortableRecords(setOf(MemoryDomain.PERSONAL)) }.isFailure)

            val passphrase = "ORION-transfer-test-2026".toCharArray()
            val encryptedBundle = source.exportEncryptedPortableBundle(
                setOf(MemoryDomain.KNOWLEDGE), passphrase
            )
            val offlineDestination = AndroidEncryptedOrionMemoryRepository(
                File(directory, "offline-destination.enc"), null, null
            )
            val offlineResult = offlineDestination.importEncryptedPortableBundle(
                encryptedBundle, passphrase, setOf(MemoryDomain.KNOWLEDGE), true
            )
            assertEquals("APPLIED", offlineResult.status)
            assertEquals(stored.record, offlineDestination.get(stored.record.id))
            val damagedBundle = encryptedBundle.copyOf().also {
                it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
            }
            assertTrue(runCatching {
                offlineDestination.importEncryptedPortableBundle(
                    damagedBundle, passphrase, setOf(MemoryDomain.KNOWLEDGE), true
                )
            }.isFailure)
            passphrase.fill('\u0000')
        } finally {
            directory.deleteRecursively()
        }
    }
    @Test
    fun portableBatchPublicationFailureLeavesNoPartialImport() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-portable-memory-atomicity-test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val source = AndroidEncryptedOrionMemoryRepository(File(directory, "source.enc"), null, null)
            val coordinator = UniversalMemoryCoordinator(source) { true }
            val first = coordinator.remember(
                com.orion.assistant.core.MemoryWriteRequest(
                    domain = MemoryDomain.KNOWLEDGE, category = "science",
                    subject = "First", content = "First record", nowEpochMillis = 1
                )
            ) as com.orion.assistant.core.MemoryWriteResult.Stored
            val second = coordinator.remember(
                com.orion.assistant.core.MemoryWriteRequest(
                    domain = MemoryDomain.KNOWLEDGE, category = "science",
                    subject = "Second", content = "Second record", nowEpochMillis = 2
                )
            ) as com.orion.assistant.core.MemoryWriteResult.Stored
            val payloads = source.exportPortableRecords(setOf(MemoryDomain.KNOWLEDGE))

            // An existing directory at the journal destination makes the single
            // publication fail deterministically after all records were staged in RAM.
            val blockedJournal = File(directory, "blocked.enc").apply { mkdirs() }
            val destination = AndroidEncryptedOrionMemoryRepository(blockedJournal, null, null)
            val result = destination.importPortableRecords(
                payloads, setOf(MemoryDomain.KNOWLEDGE), explicitlyApproved = true
            )
            assertEquals("FAILED", result.status)
            assertEquals(0L, destination.count())
            assertTrue(destination.get(first.record.id) == null)
            assertTrue(destination.get(second.record.id) == null)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun domainDeletionDoesNotEraseUnclassifiedLegacyFacts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-legacy-memory-delete-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val journal = File(directory, "facts.enc")
        val legacy = File(directory, "legacy-memory.tsv")
        val encoder = java.util.Base64.getUrlEncoder().withoutPadding()
        fun field(value: String) = encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
        legacy.writeText(
            listOf("legacy", field("ancienne_preference"), field("à conserver"), field("legacy-test"))
                .joinToString("\t"),
            Charsets.UTF_8
        )

        try {
            val repository = AndroidEncryptedOrionMemoryRepository(
                encryptedJournal = journal,
                legacyPlainJournal = null,
                legacySimpleMemoryJournal = legacy
            )
            val migratedFact = repository.snapshot().single()
            assertEquals(1L, repository.count(MemoryDomain.PERSONAL))

            // Legacy facts without an explicit universal-domain marker remain
            // readable as PERSONAL, but a domain-wide wipe must not guess consent.
            assertEquals(0, repository.deleteDomain(MemoryDomain.PERSONAL))
            assertNotNull(repository.snapshot().singleOrNull { it.id == migratedFact.id })
            assertEquals(1L, repository.count(MemoryDomain.PERSONAL))
        } finally {
            directory.deleteRecursively()
        }
    }


    @Test
    fun authenticatedJournalTamperingFailsClosedWithoutReplacingTheJournal() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-memory-tamper-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val journal = File(directory, "facts.enc")
        try {
            val repository = AndroidEncryptedOrionMemoryRepository(
                encryptedJournal = journal,
                legacyPlainJournal = null,
                legacySimpleMemoryJournal = null
            )
            val written = repository.remember(
                subject = "Utilisateur",
                predicate = "test_integrite",
                value = "valeur",
                content = "Cette mémoire doit rester authentifiée.",
                source = "instrumentation-test",
                confidence = 1.0,
                tags = emptySet()
            )
            assertEquals(OrionMemoryRelation.NEW, written.relation)
            val original = journal.readBytes()
            val damaged = original.copyOf().also {
                it[it.lastIndex] = (it.last().toInt() xor 0x01).toByte()
            }
            journal.writeBytes(damaged)

            // Construction must reject the corrupted AES-GCM journal. It must not
            // silently create an empty memory or overwrite the evidence.
            assertTrue(runCatching {
                AndroidEncryptedOrionMemoryRepository(
                    encryptedJournal = journal,
                    legacyPlainJournal = null,
                    legacySimpleMemoryJournal = null
                )
            }.isFailure)
            assertTrue(journal.readBytes().contentEquals(damaged))
        } finally {
            directory.deleteRecursively()
        }
    }


    @Test
    fun explicitMemoryClearSurvivesRepositoryRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-memory-clear-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val journal = File(directory, "facts.enc")
        try {
            val repository = AndroidEncryptedOrionMemoryRepository(
                encryptedJournal = journal,
                legacyPlainJournal = null,
                legacySimpleMemoryJournal = null
            )
            val coordinator = UniversalMemoryCoordinator(repository) { true }
            val stored = coordinator.remember(
                com.orion.assistant.core.MemoryWriteRequest(
                    domain = MemoryDomain.PERSONAL,
                    category = "preference",
                    subject = "Langue",
                    content = "Français",
                    source = "explicit-user-memory",
                    explicitlyRequested = true,
                    nowEpochMillis = 20
                )
            )
            assertTrue(stored is com.orion.assistant.core.MemoryWriteResult.Stored)
            assertEquals(1L, repository.count(MemoryDomain.PERSONAL))
            val cleared = repository.clear()
            assertTrue("Encrypted memory clear failed: ${repository.lastPersistenceFailure}", cleared)
            assertEquals(0L, repository.count())

            val restored = AndroidEncryptedOrionMemoryRepository(
                encryptedJournal = journal,
                legacyPlainJournal = null,
                legacySimpleMemoryJournal = null
            )
            assertEquals(0L, restored.count())
            assertTrue(restored.snapshot().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun conversationMemorySearchExposesOnlyPersonalDomainBeforeApplyingLimit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-memory-domain-isolation-test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val repository = AndroidEncryptedOrionMemoryRepository(
                encryptedJournal = File(directory, "facts.enc"),
                legacyPlainJournal = null,
                legacySimpleMemoryJournal = null
            )
            repository.remember(
                subject = "Utilisateur",
                predicate = "information privée",
                value = "ORION secret",
                content = "ORION secret",
                source = "explicit-user-memory",
                confidence = 1.0,
                tags = setOf("private")
            )
            val coordinator = UniversalMemoryCoordinator(repository) { true }
            val taskRecord = coordinator.remember(
                com.orion.assistant.core.MemoryWriteRequest(
                    domain = MemoryDomain.TASK,
                    category = "project",
                    subject = "ORION secret planning",
                    content = "ORION secret planning",
                    source = "task-memory",
                    nowEpochMillis = 30
                )
            ) as com.orion.assistant.core.MemoryWriteResult.Stored

            // TASK is the stronger lexical match, but it must not crowd the
            // PERSONAL result out of the conversation-facing top-1 retrieval.
            val conversationHits = repository.search("ORION secret planning", 1)
            assertEquals(1, conversationHits.size)
            assertEquals("ORION secret", conversationHits.single().content)
            assertEquals(1L, coordinator.count(MemoryDomain.TASK))
            assertEquals(taskRecord.record.id, coordinator.search(
                MemorySearchRequest(
                    query = "ORION secret planning",
                    domains = setOf(MemoryDomain.TASK),
                    limit = 1
                )
            ).single().id)
        } finally {
            directory.deleteRecursively()
        }
    }


    @Test
    fun personalMemoryScreenAndClearRemainScopedToPersonalDomain() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-personal-memory-screen-scope-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val journal = File(directory, "facts.enc")
        try {
            val repository = AndroidEncryptedOrionMemoryRepository(journal, null, null)
            val coordinator = UniversalMemoryCoordinator(repository) { true }
            val personal = coordinator.remember(
                com.orion.assistant.core.MemoryWriteRequest(
                    domain = MemoryDomain.PERSONAL,
                    category = "preference",
                    subject = "Langue",
                    content = "Français",
                    source = "explicit-user-memory",
                    explicitlyRequested = true,
                    nowEpochMillis = 10
                )
            ) as com.orion.assistant.core.MemoryWriteResult.Stored
            val task = coordinator.remember(
                com.orion.assistant.core.MemoryWriteRequest(
                    domain = MemoryDomain.TASK,
                    category = "project",
                    subject = "Projet ORION",
                    content = "Étape de développement",
                    source = "task-memory",
                    nowEpochMillis = 20
                )
            ) as com.orion.assistant.core.MemoryWriteResult.Stored
            val knowledge = coordinator.remember(
                com.orion.assistant.core.MemoryWriteRequest(
                    domain = MemoryDomain.KNOWLEDGE,
                    category = "science",
                    subject = "Physique",
                    content = "Connaissance scientifique",
                    source = "knowledge-library",
                    nowEpochMillis = 30
                )
            ) as com.orion.assistant.core.MemoryWriteResult.Stored

            assertEquals(listOf(personal.record.id), repository.personalSnapshot().map { it.id })
            assertTrue(repository.clearPersonal())
            assertTrue(repository.personalSnapshot().isEmpty())
            assertEquals(0L, coordinator.count(MemoryDomain.PERSONAL))
            assertNotNull(repository.get(task.record.id))
            assertNotNull(repository.get(knowledge.record.id))
            assertEquals(1L, coordinator.count(MemoryDomain.TASK))
            assertEquals(1L, coordinator.count(MemoryDomain.KNOWLEDGE))

            val restored = AndroidEncryptedOrionMemoryRepository(journal, null, null)
            assertTrue(restored.personalSnapshot().isEmpty())
            assertNotNull(restored.get(task.record.id))
            assertNotNull(restored.get(knowledge.record.id))
        } finally {
            directory.deleteRecursively()
        }
    }

}
