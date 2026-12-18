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
    fun personalDomainClearPreservesKnowledgeAndTaskRecordsAcrossReload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-memory-domain-clear-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val journal = File(directory, "facts.enc")
        try {
            val repository = AndroidEncryptedOrionMemoryRepository(journal, null, null)
            val coordinator = UniversalMemoryCoordinator(repository) { true }
            fun remember(domain: MemoryDomain, subject: String) {
                val result = coordinator.remember(
                    com.orion.assistant.core.MemoryWriteRequest(
                        domain = domain,
                        category = "domain-clear-test",
                        subject = subject,
                        content = "Contenu de test pour $subject",
                        source = "instrumentation-test",
                        explicitlyRequested = domain == MemoryDomain.PERSONAL,
                        nowEpochMillis = 30
                    )
                )
                assertTrue("Expected stored record for $domain/$subject",
                    result is com.orion.assistant.core.MemoryWriteResult.Stored)
            }

            remember(MemoryDomain.PERSONAL, "Préférence personnelle")
            remember(MemoryDomain.KNOWLEDGE, "Connaissance universelle")
            remember(MemoryDomain.TASK, "Livrable agent")
            assertTrue(repository.snapshotUnclassified().isEmpty())

            assertEquals(1, repository.deleteDomain(MemoryDomain.PERSONAL))
            assertEquals(0L, repository.count(MemoryDomain.PERSONAL))
            assertEquals(1L, repository.count(MemoryDomain.KNOWLEDGE))
            assertEquals(1L, repository.count(MemoryDomain.TASK))
            assertTrue(repository.snapshot(MemoryDomain.PERSONAL).isEmpty())
            assertEquals(1, repository.snapshot(MemoryDomain.KNOWLEDGE).size)
            assertEquals(1, repository.snapshot(MemoryDomain.TASK).size)
            assertEquals(null, repository.lastPersistenceFailure)

            val restored = AndroidEncryptedOrionMemoryRepository(journal, null, null)
            assertEquals(0L, restored.count(MemoryDomain.PERSONAL))
            assertEquals(1L, restored.count(MemoryDomain.KNOWLEDGE))
            assertEquals(1L, restored.count(MemoryDomain.TASK))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun taskProjectionReconciliationIsScopedAndPersistsInOneBatch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "orion-task-projection-reconcile-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val repository = AndroidEncryptedOrionMemoryRepository(
            File(directory, "facts.enc"), null, null
        )
        try {
            val coordinator = UniversalMemoryCoordinator(repository) { true }
            fun store(subject: String, content: String, category: String, source: String) =
                coordinator.remember(
                    com.orion.assistant.core.MemoryWriteRequest(
                        domain = MemoryDomain.TASK, category = category,
                        subject = subject, content = content, source = source,
                        nowEpochMillis = 40
                    )
                ) as com.orion.assistant.core.MemoryWriteResult.Stored

            val stale = store(
                "Old deliverable [task-1]", "Old output",
                "agent-deliverable", "orion://agent-tasks/task-1"
            )
            val unrelated = store(
                "User task", "Keep this record",
                "user-task", "orion://user/tasks/1"
            )
            val current = store(
                "Current deliverable [task-1]", "Corrected output",
                "agent-deliverable", "orion://agent-tasks/task-1"
            )

            assertTrue(repository.applyTaskProjectionReconciliation(
                removeIds = listOf(stale.record.id),
                upsertRecords = listOf(current.record)
            ))
            assertEquals(null, repository.get(stale.record.id))
            assertNotNull(repository.get(current.record.id))
            assertNotNull(repository.get(unrelated.record.id))

            val restored = AndroidEncryptedOrionMemoryRepository(
                File(directory, "facts.enc"), null, null
            )
            assertEquals(null, restored.get(stale.record.id))
            assertNotNull(restored.get(current.record.id))
            assertNotNull(restored.get(unrelated.record.id))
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

}
