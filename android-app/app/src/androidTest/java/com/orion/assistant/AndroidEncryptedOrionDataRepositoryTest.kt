package com.orion.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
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
    fun privateEncryptedFileWritesAreAtomicPrivateAndRejectSymlinkTargets() {
        val root = File(context.cacheDir, "orion-private-file-io-${System.nanoTime()}").apply { mkdirs() }
        val target = File(root, "journal.enc")
        val outside = File(root.parentFile, "orion-private-file-outside-${System.nanoTime()}.txt")
        try {
            AndroidPrivateFileIO.atomicWrite(target, byteArrayOf(1, 2, 3))
            assertEquals(listOf<Byte>(1, 2, 3), AndroidPrivateFileIO.readSafe(target, 16).toList())
            assertEquals(
                setOf(java.nio.file.attribute.PosixFilePermission.OWNER_READ, java.nio.file.attribute.PosixFilePermission.OWNER_WRITE),
                java.nio.file.Files.getPosixFilePermissions(target.toPath())
            )
            outside.writeText("untouched", Charsets.UTF_8)
            java.nio.file.Files.delete(target.toPath())
            java.nio.file.Files.createSymbolicLink(target.toPath(), outside.toPath())
            assertFailsWith<IllegalArgumentException> {
                AndroidPrivateFileIO.atomicWrite(target, byteArrayOf(9, 9, 9))
            }
            assertEquals("untouched", outside.readText(Charsets.UTF_8))
        } finally {
            root.deleteRecursively()
            outside.delete()
        }
    }

    @Test
    fun directLegacyPersonalMemoryWritesAreRejectedOutsideCoreCoordinator() {
        val root = File(context.cacheDir, "orion-direct-memory-write-${System.nanoTime()}")
        val repository = AndroidEncryptedOrionMemoryRepository(File(root, "facts.enc"))
        try {
            assertFailsWith<SecurityException> {
                repository.remember(
                    subject = "Utilisateur", predicate = "préférence", value = "privée",
                    content = "écriture sans approbation", source = "test", confidence = 0.9,
                    tags = setOf("test")
                )
            }
            assertTrue(repository.snapshot().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun legacyMigrationRequiresApprovalAndPreservesPlaintextUntilSeparatePurge() {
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
                legacyHistory,
                conversationMemoryEnabled = true
            )

            assertEquals("LEGACY_PRESENT", repository.legacyMigrationStatus())
            assertTrue(repository.search("confidentiel", 5).isEmpty())
            assertTrue(repository.loadConversationHistory().isEmpty())
            assertEquals("APPROVAL_REQUIRED", repository.migrateLegacyData(false))
            assertTrue(legacyKnowledge.isFile)
            assertTrue(legacyHistory.isFile)

            assertEquals("VERIFIED_PENDING_PURGE", repository.migrateLegacyData(true))
            assertEquals("Contenu confidentiel", repository.search("confidentiel", 5).single().content)
            assertEquals(
                listOf("Utilisateur: conversation confidentielle"),
                repository.loadConversationHistory()
            )
            val knowledgeBackup = File(knowledgeDir, "knowledge.tsv.pre-encryption.bak.enc")
            val historyBackup = File(historyDir, "history.tsv.pre-encryption.bak.enc")
            assertTrue(knowledgeBackup.isFile)
            assertTrue(historyBackup.isFile)
            assertFalse(String(knowledgeBackup.readBytes()).contains("Contenu confidentiel"))
            assertFalse(String(historyBackup.readBytes()).contains("conversation confidentielle"))
            assertTrue(legacyKnowledge.isFile)
            assertTrue(legacyHistory.isFile)
            assertFalse(String(File(knowledgeDir, "knowledge.enc").readBytes()).contains("Contenu confidentiel"))
            assertFalse(String(File(historyDir, "history.enc").readBytes()).contains("conversation confidentielle"))

            assertFalse(repository.purgeLegacyPlaintextSources(false))
            assertTrue(legacyKnowledge.isFile)
            assertTrue(legacyHistory.isFile)
            assertTrue(repository.purgeLegacyPlaintextSources(true))
            assertFalse(legacyKnowledge.exists())
            assertFalse(legacyHistory.exists())

            val restored = AndroidEncryptedOrionDataRepository(
                File(knowledgeDir, "knowledge.enc"),
                File(historyDir, "history.enc"),
                conversationMemoryEnabled = true
            )
            assertEquals("Contenu confidentiel", restored.search("confidentiel", 5).single().content)
            assertEquals(listOf("Utilisateur: conversation confidentielle"), restored.loadConversationHistory())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun structuredMemoryMigrationRequiresApprovalAndPreservesSourcesUntilSeparatePurge() {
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
            assertEquals("LEGACY_PRESENT", repository.legacyMigrationStatus())
            assertTrue(repository.snapshot().isEmpty())
            assertTrue(legacyFacts.isFile)
            assertTrue(legacySimple.isFile)
            assertEquals("APPROVAL_REQUIRED", repository.migrateLegacyMemory(false))
            assertEquals("VERIFIED_PENDING_PURGE", repository.migrateLegacyMemory(true))

            val facts = repository.snapshot()
            assertTrue(facts.any { it.content == "Préférence linguistique française" })
            assertTrue(facts.any { it.content == "Note simple migrée" })
            val factsBackup = File(memoryDir, "facts.tsv.pre-encryption.bak.enc")
            val simpleBackup = File(memoryDir, "memory.tsv.pre-encryption.bak.enc")
            assertTrue(factsBackup.isFile)
            assertTrue(simpleBackup.isFile)
            assertFalse(String(factsBackup.readBytes()).contains("Préférence"))
            assertFalse(String(simpleBackup.readBytes()).contains("Note simple"))
            assertTrue(legacyFacts.isFile)
            assertTrue(legacySimple.isFile)
            assertFalse(repository.purgeLegacyPlaintextSources(false))
            assertTrue(legacyFacts.isFile)
            assertTrue(legacySimple.isFile)
            assertTrue(repository.purgeLegacyPlaintextSources(true))
            assertFalse(legacyFacts.exists())
            assertFalse(legacySimple.exists())

            val restored = AndroidEncryptedOrionMemoryRepository(encryptedJournal = encrypted)
            assertTrue(restored.snapshot().any { it.content == "Préférence linguistique française" })
            assertTrue(restored.snapshot().any { it.content == "Note simple migrée" })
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
            assertTrue(repository.saveExplicitly(OrionKnowledgeItem("Titre", "Texte privé", "test"), explicitlyApproved = true))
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
            val data = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)
            assertTrue(data.saveConversationHistory(listOf("Historique privé"), explicitlyApproved = true))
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


    @Test
    fun persistentKnowledgeAndConversationWritesRequireExplicitConsent() {
        val root = File(context.cacheDir, "orion-data-consent-${System.nanoTime()}")
        val knowledge = File(root, "knowledge.enc")
        val history = File(root, "history.enc")
        try {
            val disabled = AndroidEncryptedOrionDataRepository(knowledge, history)
            val item = OrionKnowledgeItem("Titre", "Contenu")
            assertFalse(disabled.save(item))
            assertFalse(disabled.saveExplicitly(item, explicitlyApproved = false))
            assertFalse(disabled.saveConversationHistory(listOf("Question"), explicitlyApproved = true))
            assertTrue(disabled.loadConversationHistory().isEmpty())
            assertTrue(disabled.listConversationIds().isEmpty())

            val enabled = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)
            assertTrue(enabled.saveExplicitly(item, explicitlyApproved = true))
            assertTrue(enabled.saveConversationHistory(listOf("Question"), explicitlyApproved = true))
            assertEquals(listOf("Question"), enabled.loadConversationHistory())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun localOcrExtractsTextFromRasterImageAndPdfPage() {
        val bitmap = Bitmap.createBitmap(1200, 320, Bitmap.Config.ARGB_8888)
        val imageBytes = ByteArrayOutputStream().use { output ->
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            canvas.drawText(
                "ORION OCR TEST",
                60f,
                190f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 100f
                    isFakeBoldText = true
                }
            )
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            output.toByteArray()
        }
        bitmap.recycle()

        val pdfBytes = ByteArrayOutputStream().use { output ->
            val pdf = PdfDocument()
            val page = pdf.startPage(
                PdfDocument.PageInfo.Builder(612, 792, 1).create()
            )
            page.canvas.drawColor(Color.WHITE)
            page.canvas.drawText(
                "ORION PDF OCR",
                50f,
                120f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 48f
                    isFakeBoldText = true
                }
            )
            pdf.finishPage(page)
            pdf.writeTo(output)
            pdf.close()
            output.toByteArray()
        }

        val ocr = AndroidDocumentOcr(context)
        assertTrue(ocr.extractImageText(imageBytes).contains("ORION", ignoreCase = true))
        assertTrue(ocr.extractPdf(pdfBytes).contains("ORION", ignoreCase = true))
    }

    @Test
    fun encryptedConversationSessionsRemainIsolatedAcrossReloadAndDeletion() {
        val root = File(context.cacheDir, "orion-conversation-sessions-${System.nanoTime()}")
        val knowledge = File(root, "knowledge.enc")
        val history = File(root, "history.enc")
        try {
            val first = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)
            assertTrue(first.saveConversationHistory("session_empty", emptyList(), explicitlyApproved = true))
            assertTrue(first.saveConversationHistory("session_alpha", listOf("MOI: sujet alpha"), explicitlyApproved = true))
            assertTrue(first.saveConversationHistory("session_beta", listOf("MOI: sujet beta"), explicitlyApproved = true))
            assertTrue(first.saveConversationHistory("session_alpha", listOf(
                "MOI: sujet alpha", "ORION: réponse alpha"
            ), explicitlyApproved = true))
            assertEquals(listOf("MOI: sujet alpha", "ORION: réponse alpha"),
                first.loadConversationHistory("session_alpha"))
            assertEquals(listOf("MOI: sujet beta"), first.loadConversationHistory("session_beta"))
            assertEquals(setOf("session_alpha", "session_beta", "session_empty"), first.listConversationIds().toSet())

            val restored = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)
            assertEquals(listOf("ORION: réponse alpha"), restored.loadConversationHistory("session_alpha", 1))
            assertEquals(listOf("MOI: sujet beta"), restored.loadConversationHistory("session_beta"))
            assertTrue(restored.listConversationIds().contains("session_empty"))
            assertTrue(restored.loadConversationHistory("session_empty").isEmpty())
            assertTrue(restored.deleteConversation("session_alpha"))
            assertTrue(restored.loadConversationHistory("session_alpha").isEmpty())
            assertEquals(listOf("MOI: sujet beta"), restored.loadConversationHistory("session_beta"))

            val afterDeletion = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)
            assertFalse(afterDeletion.listConversationIds().contains("session_alpha"))
            assertEquals(listOf("MOI: sujet beta"), afterDeletion.loadConversationHistory("session_beta"))
            assertFalse(afterDeletion.saveConversationHistory("../escape", listOf("invalid id"), explicitlyApproved = true))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun separateRepositoryInstancesRefreshSharedJournalsBeforeReadModifyWrite() {
        val root = File(context.cacheDir, "orion-data-multi-instance-${System.nanoTime()}")
        val knowledge = File(root, "knowledge.enc")
        val history = File(root, "history.enc")
        try {
            val uiRepository = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)
            val workerRepository = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)

            assertTrue(uiRepository.saveExplicitly(OrionKnowledgeItem("Alpha", "Connaissance Alpha"), explicitlyApproved = true))
            assertTrue(workerRepository.saveExplicitly(OrionKnowledgeItem("Beta", "Connaissance Beta"), explicitlyApproved = true))
            assertTrue(uiRepository.saveExplicitly(OrionKnowledgeItem("Gamma", "Connaissance Gamma"), explicitlyApproved = true))

            assertTrue(uiRepository.saveConversationHistory("session_ui", listOf("UI: première entrée"), explicitlyApproved = true))
            assertTrue(workerRepository.saveConversationHistory("session_worker", listOf("Worker: résultat SESHAT"), explicitlyApproved = true))
            assertTrue(uiRepository.saveConversationHistory("session_ui", listOf(
                "UI: première entrée", "UI: seconde entrée"
            ), explicitlyApproved = true))

            val restored = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)
            assertEquals(setOf("Alpha", "Beta", "Gamma"), restored.listKnowledge().map { it.title }.toSet())
            assertEquals(setOf("session_ui", "session_worker"), restored.listConversationIds().toSet())
            assertEquals(
                listOf("Worker: résultat SESHAT"),
                restored.loadConversationHistory("session_worker")
            )
            assertEquals(
                listOf("UI: première entrée", "UI: seconde entrée"),
                restored.loadConversationHistory("session_ui")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun encryptedRepositoryRejectsOversizedEntriesAndCapsConversationCount() {
        val root = File(context.cacheDir, "orion-data-bounds-${System.nanoTime()}")
        val knowledge = File(root, "knowledge.enc")
        val history = File(root, "history.enc")
        try {
            val repository = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)
            assertFalse(repository.saveExplicitly(OrionKnowledgeItem("x".repeat(301), "Contenu valide"), explicitlyApproved = true))
            assertFalse(repository.saveExplicitly(OrionKnowledgeItem("Titre valide", "x".repeat(8_001)), explicitlyApproved = true))
            assertFalse(repository.saveExplicitly(OrionKnowledgeItem("Titre valide", "Contenu valide", "x".repeat(2_001)), explicitlyApproved = true))
            assertFalse(repository.saveConversationHistory("oversized", listOf("x".repeat(8_001)), explicitlyApproved = true))

            repeat(50) { index ->
                assertTrue(repository.saveConversationHistory("session_$index", listOf("Entrée $index"), explicitlyApproved = true))
            }
            assertFalse(repository.saveConversationHistory("session_51", listOf("Au-delà de la limite"), explicitlyApproved = true))

            val restored = AndroidEncryptedOrionDataRepository(knowledge, history, conversationMemoryEnabled = true)
            assertEquals(50, restored.listConversationIds().size)
            assertTrue(restored.loadConversationHistory("session_49").contains("Entrée 49"))
            assertFalse(restored.listConversationIds().contains("session_51"))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
}
