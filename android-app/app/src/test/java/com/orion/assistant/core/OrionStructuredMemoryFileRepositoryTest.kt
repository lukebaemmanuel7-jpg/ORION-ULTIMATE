package com.orion.assistant.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionStructuredMemoryFileRepositoryTest {
    @Test fun factsSurviveRepositoryRestart() {
        val directory = createTempDir(prefix = "orion-memory-test")
        try {
            val journal = File(directory, "memory/facts.tsv")
            val first = OrionStructuredMemoryFileRepository(journal) { 100L }
            val result = first.remember(
                subject = "ORION", predicate = "mode", value = "offline",
                content = "ORION peut fonctionner hors ligne.",
                source = "test", confidence = 0.9
            )
            assertEquals(OrionMemoryRelation.NEW, result.relation)

            val reopened = OrionStructuredMemoryFileRepository(journal) { 200L }
            val hits = reopened.search("fonctionner hors ligne", 5)
            assertEquals(1, hits.size)
            assertTrue(hits.single().content.contains("hors ligne"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun duplicateAndContradictionAreReported() {
        val directory = createTempDir(prefix = "orion-memory-test")
        try {
            val repository = OrionStructuredMemoryFileRepository(File(directory, "facts.tsv"))
            val first = repository.remember("ORION", "mode", "actif", "Mode actif", "test")
            val duplicate = repository.remember("ORION", "mode", "actif", "Mode actif", "test")
            val contradiction = repository.remember("ORION", "mode", "non actif", "Mode inactif", "test")
            assertEquals(OrionMemoryRelation.NEW, first.relation)
            assertEquals(OrionMemoryRelation.DUPLICATE, duplicate.relation)
            assertEquals(OrionMemoryRelation.CONTRADICTION, contradiction.relation)
            assertFalse(repository.conflicts().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }
}
