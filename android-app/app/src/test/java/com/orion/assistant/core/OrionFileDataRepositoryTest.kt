package com.orion.assistant.core

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionFileDataRepositoryTest {

    @Test
    fun frenchAccentAndAccentlessQueriesFindSameKnowledge() {
        val root = Files.createTempDirectory("orion-data-search").toFile()
        try {
            val store = OrionFileDataStore(root)
            assertTrue(store.remember("Télécommunication", "La télécommunication transmet des informations à distance."))
            val accented = store.memoryRepository.search("télécommunication", 5)
            val plain = store.memoryRepository.search("telecommunication", 5)
            assertEquals(1, accented.size)
            assertEquals(accented, plain)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun titleMatchRanksAheadOfBodyOnlyMatch() {
        val root = Files.createTempDirectory("orion-data-rank").toFile()
        try {
            val store = OrionFileDataStore(root)
            assertTrue(store.remember("Notes générales", "La télécommunication permet de transmettre des données."))
            assertTrue(store.remember("Télécommunication", "Définition et principes fondamentaux."))
            val result = store.memoryRepository.search("télécommunication", 2)
            assertEquals("Télécommunication", result.first().title)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun duplicateMemoryIsNotPersistedTwice() {
        val root = Files.createTempDirectory("orion-data-dedup").toFile()
        try {
            val store = OrionFileDataStore(root)
            assertTrue(store.remember("Rappel", "Texte conservé"))
            assertFalse(store.remember("Rappel", "Texte conservé"))
            assertEquals(1, store.counts().first)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun conversationHistoryRoundTripsUnicodeAndNewlinesInOrder() {
        val root = Files.createTempDirectory("orion-data-history").toFile()
        try {
            val store = OrionFileDataStore(root)
            val entries = listOf("Utilisateur: Bonjour", "ORION: Réponse française\nDeuxième ligne", "Utilisateur: Fin")
            assertTrue(store.saveConversationHistory(entries))
            assertEquals(entries, store.loadConversationHistory())
            assertTrue(store.clearConversationHistory())
            assertTrue(store.loadConversationHistory().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }
    @Test
    fun encryptedStoreMigratesMemoryKnowledgeAndHistoryBeforeRemovingPlaintext() {
        val root = Files.createTempDirectory("orion-data-encryption").toFile()
        try {
            val legacy = OrionFileDataStore(root)
            assertTrue(legacy.remember("Mémoire", "Contenu privé"))
            assertTrue(legacy.learn("Connaissance", "Fait conservé", "https://example.org"))
            val history = listOf("Utilisateur: Bonjour", "ORION: Réponse")
            assertTrue(legacy.saveConversationHistory(history))

            val cipher = object : OrionDataCipher {
                override fun encrypt(plain: ByteArray): ByteArray = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
                override fun decrypt(encrypted: ByteArray): ByteArray = encrypted.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
            }
            val secured = OrionFileDataStore(root, cipher)
            assertEquals(1, secured.memoryRepository.search("Mémoire", 5).size)
            assertEquals(1, secured.knowledgeRepository.search("Connaissance", 5).size)
            assertEquals(history, secured.loadConversationHistory())

            val data = secured.dataDirectory
            assertTrue(java.io.File(data, "memory/memory.enc").isFile)
            assertTrue(java.io.File(data, "knowledge/knowledge.enc").isFile)
            assertTrue(java.io.File(data, "conversations/history.enc").isFile)
            assertFalse(java.io.File(data, "memory/memory.tsv").exists())
            assertFalse(java.io.File(data, "knowledge/knowledge.tsv").exists())
            assertFalse(java.io.File(data, "conversations/history.tsv").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun encryptedStoreDoesNotSilentlyReplaceUnreadableCiphertextWithEmptyData() {
        val root = Files.createTempDirectory("orion-data-corrupt").toFile()
        try {
            val data = java.io.File(root, "data/memory").apply { mkdirs() }
            java.io.File(data, "memory.enc").writeBytes(byteArrayOf(1, 2, 3))
            val cipher = object : OrionDataCipher {
                override fun encrypt(plain: ByteArray) = plain
                override fun decrypt(encrypted: ByteArray): ByteArray = error("authentication failed")
            }
            val secured = OrionFileDataStore(root, cipher)
            val failure = runCatching { secured.memoryRepository.search("test", 5) }.exceptionOrNull()
            assertTrue(failure != null)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun newWritesUseCiphertextForEveryDataCategory() {
        val root = Files.createTempDirectory("orion-data-new-encrypted").toFile()
        try {
            val cipher = object : OrionDataCipher {
                override fun encrypt(plain: ByteArray): ByteArray = byteArrayOf(0x7F) + plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray().reversedArray()
                override fun decrypt(encrypted: ByteArray): ByteArray {
                    require(encrypted.firstOrNull() == 0x7F.toByte())
                    return encrypted.drop(1).toByteArray().reversedArray().map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
                }
            }
            val store = OrionFileDataStore(root, cipher)
            assertTrue(store.remember("Mémoire", "Donnée privée"))
            assertTrue(store.learn("Savoir", "Connaissance privée", "https://example.org"))
            assertTrue(store.saveConversationHistory(listOf("Échange privé")))
            val data = store.dataDirectory
            val paths = listOf("memory/memory", "knowledge/knowledge", "conversations/history")
            paths.forEach { stem ->
                val encrypted = java.io.File(data, "$stem.enc")
                val plaintext = java.io.File(data, "$stem.tsv")
                assertTrue(encrypted.isFile)
                assertFalse(plaintext.exists())
                assertEquals(0x7F.toByte(), encrypted.readBytes().first())
            }
        } finally {
            root.deleteRecursively()
        }
    }

}
