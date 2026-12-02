package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionIntelligentMemoryTest {
    @Test
    fun identifiesFrenchOppositeStateAsMemoryConflict() {
        val memory = OrionIntelligentMemory(clockMillis = { 100L })
        val first = memory.remember(
            subject = "Réseau ORION",
            predicate = "état",
            value = "actif",
            content = "Le réseau ORION est actif.",
            source = "configuration"
        )
        val second = memory.remember(
            subject = "Réseau ORION",
            predicate = "état",
            value = "inactif",
            content = "Le réseau ORION est inactif.",
            source = "diagnostic"
        )

        assertEquals(OrionMemoryRelation.NEW, first.relation)
        assertEquals(OrionMemoryRelation.CONTRADICTION, second.relation)
        assertEquals(listOf(first.storedFact.id), second.conflictingFactIds)
        assertEquals(1, memory.conflicts().size)
    }

    @Test
    fun recognizesAccentedFrenchActivationOppositesAfterNormalization() {
        val memory = OrionIntelligentMemory()
        memory.remember("Microphone", "autorisation", "activé", "Microphone activé", "paramètre")
        val result = memory.remember(
            "Microphone", "autorisation", "désactivé",
            "Microphone désactivé", "état système"
        )

        assertEquals(OrionMemoryRelation.CONTRADICTION, result.relation)
        assertEquals(1, result.conflictingFactIds.size)
    }

    @Test
    fun duplicateMemoryDoesNotCreateAnotherFact() {
        val memory = OrionIntelligentMemory()
        val first = memory.remember("ORION", "version", "0.8", "Version installée 0.8", "app")
        val duplicate = memory.remember("orion", "VERSION", "0.8", "Autre texte", "app")

        assertEquals(OrionMemoryRelation.DUPLICATE, duplicate.relation)
        assertEquals(first.storedFact.id, duplicate.storedFact.id)
        assertEquals(1, memory.snapshot().size)
    }

    @Test
    fun lexicalFallbackFindsRelevantStoredFactsWithoutEmbeddings() {
        val memory = OrionIntelligentMemory(embeddingProvider = null)
        memory.remember(
            "Télécommunication",
            "définition",
            "transmission à distance",
            "La télécommunication transmet des informations à distance.",
            "cours"
        )

        val results = memory.search("définition télécommunication", 5)

        assertEquals(1, results.size)
        assertTrue(results.single().score > 0.0)
        assertEquals(false, results.single().semantic)
    }

    @Test
    fun restoreReplacesSnapshotAndKeepsStableFactIdentifiers() {
        val source = OrionIntelligentMemory()
        val saved = source.remember("ORION", "mode", "local", "Mode local", "user").storedFact
        val target = OrionIntelligentMemory()
        target.remember("Ancien", "fait", "à supprimer", "Ancien fait", "user")

        target.restore(listOf(saved))

        assertEquals(listOf(saved.id), target.snapshot().map { it.id })
        assertEquals(1, target.search("ORION mode local", 3).size)
    }
}
