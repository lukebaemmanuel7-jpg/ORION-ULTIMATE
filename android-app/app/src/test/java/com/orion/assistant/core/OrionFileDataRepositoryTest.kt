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
}
