package com.orion.assistant.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionFileDataRepositoryTest {

    @Test
    fun legacyStoreRejectsEveryPlaintextWritePath() {
        val root = Files.createTempDirectory("orion-plaintext-disabled").toFile()
        try {
            val store = OrionFileDataStore(root)
            assertFalse(store.remember("secret", "private content"))
            assertFalse(store.learn("secret", "private content", "test"))
            assertFalse(store.saveConversationHistory(listOf("private conversation")))
            assertFalse(store.memoryRepository.save(OrionKnowledgeItem("secret", "private content")))
            assertFalse(store.knowledgeRepository.save(OrionKnowledgeItem("secret", "private content")))
            assertTrue(File(store.dataDirectory, "memory/memory.tsv").let { !it.exists() })
            assertTrue(File(store.dataDirectory, "knowledge/knowledge.tsv").let { !it.exists() })
            assertTrue(File(store.dataDirectory, "conversations/history.tsv").let { !it.exists() })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun legacyStoreDoesNotReadPlaintextHistoryOrKnowledge() {
        val root = Files.createTempDirectory("orion-plaintext-no-read").toFile()
        try {
            val store = OrionFileDataStore(root)
            val memory = File(store.dataDirectory, "memory/memory.tsv")
            val knowledge = File(store.dataDirectory, "knowledge/knowledge.tsv")
            val history = File(store.dataDirectory, "conversations/history.tsv")
            listOf(memory, knowledge, history).forEach { file ->
                assertTrue(file.parentFile!!.mkdirs() || file.parentFile!!.isDirectory)
                file.writeText("c2VjcmV0\tdmFsdWU=\n")
            }
            assertEquals(0 to 0, store.counts())
            assertTrue(store.listMemory().isEmpty())
            assertTrue(store.listKnowledge().isEmpty())
            assertTrue(store.loadConversationHistory().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dataDirectoryIsExposedOnlyAsEncryptedRepositoryRoot() {
        val root = Files.createTempDirectory("orion-data-root").toFile()
        try {
            val store = OrionFileDataStore(root)
            assertEquals(File(root, "data").canonicalFile, store.dataDirectory.canonicalFile)
            assertFalse(store.dataDirectory.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
