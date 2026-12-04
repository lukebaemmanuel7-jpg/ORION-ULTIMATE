package com.orion.assistant

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.OrionKnowledgeItem
import java.io.File
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionDataRepositoryTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun legacyMigrationCreatesRecoveryCopiesAndRemovesPlaintextOnlyAfterVerification() {
        val root = File(context.cacheDir, "orion-data-migration-${System.nanoTime()}")
        val knowledgeDir = File(root, "knowledge").apply { mkdirs() }
        val historyDir = File(root, "conversations").apply { mkdirs() }
        val legacyKnowledge = File(knowledgeDir, "knowledge.tsv")
        val legacyHistory = File(historyDir, "history.tsv")
        val knowledgeLine = listOf(
            "legacy-id", "Titre confidentiel", "Contenu confidentiel", "source-test"
        ).joinToString("\t") { encode(it) }
        val historyLine = encode("Utilisateur: conversation confidentielle")
        legacyKnowledge.writeText(knowledgeLine + "\n")
        legacyHistory.writeText(historyLine + "\n")

        try {
            val repository = AndroidEncryptedOrionDataRepository(
                File(knowledgeDir, "knowledge.enc"),
                File(historyDir, "history.enc"),
                legacyKnowledge,
                legacyHistory
            )

            assertEquals("Contenu confidentiel", repository.search("confidentiel", 5).single().content)
            assertEquals(
                listOf("Utilisateur: conversation confidentielle"),
                repository.loadConversationHistory()
            )
            assertTrue(File(knowledgeDir, "knowledge.tsv.pre-encryption.bak.enc").isFile)
            assertTrue(File(historyDir, "history.tsv.pre-encryption.bak.enc").isFile)
            assertFalse(String(File(knowledgeDir, "knowledge.tsv.pre-encryption.bak.enc").readBytes()).contains("Contenu confidentiel"))
            assertFalse(String(File(historyDir, "history.tsv.pre-encryption.bak.enc").readBytes()).contains("conversation confidentielle"))
            assertFalse(legacyKnowledge.exists())
            assertFalse(legacyHistory.exists())
            assertFalse(String(File(knowledgeDir, "knowledge.enc").readBytes()).contains("Contenu confidentiel"))
            assertFalse(String(File(historyDir, "history.enc").readBytes()).contains("conversation confidentielle"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun structuredMemoryMigrationBacksUpBothLegacyFormatsBeforeRemoval() {
        val root = File(context.cacheDir, "orion-memory-migration-${System.nanoTime()}")
        val memoryDir = File(root, "memory").apply { mkdirs() }
        val encrypted = File(memoryDir, "facts.enc")
        val legacyFacts = File(memoryDir, "facts.tsv")
        val legacySimple = File(memoryDir, "memory.tsv")
        legacyFacts.writeText(
            listOf(
                "fact-legacy", "Utilisateur", "préférence", "français",
                "Préférence linguistique française", "legacy-test", "1764800000000",
                "0.9", "legacy"
            ).joinToString("\t") { encode(it) } + "\n"
        )
        legacySimple.writeText(
            listOf("legacy-id", "Ancienne note", "Note simple migrée", "legacy-simple")
                .joinToString("\t") { encode(it) } + "\n"
        )

        try {
            val repository = AndroidEncryptedOrionMemoryRepository(
                encryptedJournal = encrypted,
                legacyPlainJournal = legacyFacts,
                legacySimpleMemoryJournal = legacySimple
            )
            val facts = repository.snapshot()
            assertTrue(facts.any { it.content == "Préférence linguistique française" })
            assertTrue(facts.any { it.content == "Note simple migrée" })
            assertTrue(File(memoryDir, "facts.tsv.pre-encryption.bak.enc").isFile)
            assertTrue(File(memoryDir, "memory.tsv.pre-encryption.bak.enc").isFile)
            assertFalse(String(File(memoryDir, "facts.tsv.pre-encryption.bak.enc").readBytes()).contains("Préférence"))
            assertFalse(String(File(memoryDir, "memory.tsv.pre-encryption.bak.enc").readBytes()).contains("Note simple"))
            assertFalse(legacyFacts.exists())
            assertFalse(legacySimple.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun encryptedJournalTamperingFailsClosed() {
        val root = File(context.cacheDir, "orion-data-tamper-${System.nanoTime()}")
        val knowledge = File(root, "knowledge.enc")
        val history = File(root, "history.enc")
        try {
            val repository = AndroidEncryptedOrionDataRepository(knowledge, history)
            assertTrue(repository.save(OrionKnowledgeItem("Titre", "Texte privé", "test")))
            val bytes = knowledge.readBytes()
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
            knowledge.writeBytes(bytes)

            assertThrows(Exception::class.java) {
                AndroidEncryptedOrionDataRepository(knowledge, history)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun historyAndStructuredMemoryCiphertextTamperingFailClosed() {
        val root = File(context.cacheDir, "orion-memory-tamper-${System.nanoTime()}")
        val knowledge = File(root, "knowledge.enc")
        val history = File(root, "history.enc")
        val memory = File(root, "memory/facts.enc")
        try {
            val data = AndroidEncryptedOrionDataRepository(knowledge, history)
            assertTrue(data.saveConversationHistory(listOf("Historique privé")))
            val historyBytes = history.readBytes()
            historyBytes[historyBytes.lastIndex] = (historyBytes.last().toInt() xor 0x01).toByte()
            history.writeBytes(historyBytes)
            assertThrows(Exception::class.java) {
                AndroidEncryptedOrionDataRepository(knowledge, history)
            }

            val memoryRepository = AndroidEncryptedOrionMemoryRepository(memory)
            memoryRepository.remember(
                subject = "Utilisateur",
                predicate = "préférence",
                value = "français",
                content = "Information privée",
                source = "instrumented-test",
                confidence = 0.9,
                tags = setOf("test")
            )
            val memoryBytes = memory.readBytes()
            memoryBytes[memoryBytes.lastIndex] = (memoryBytes.last().toInt() xor 0x01).toByte()
            memory.writeBytes(memoryBytes)
            assertThrows(Exception::class.java) {
                AndroidEncryptedOrionMemoryRepository(memory)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
}
