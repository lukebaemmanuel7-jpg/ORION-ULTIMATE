package com.orion.assistant.core

import com.orion.assistant.core.OrionUnifiedSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionUnifiedSearchEngineTest {
    @Test fun combinesProvidersAndDeduplicatesBySource() {
        val first = OrionSearchProvider { _, _ ->
            listOf(
                OrionKnowledgeItem("Télécommunication", "Réseaux et transmission", "https://example.org/a"),
                OrionKnowledgeItem("Autre", "Information complémentaire", "https://example.org/b")
            )
        }
        val second = OrionSearchProvider { _, _ ->
            listOf(
                OrionKnowledgeItem("Doublon", "Même source", "https://example.org/a"),
                OrionKnowledgeItem("Troisième", "Autre contenu", "https://example.org/c")
            )
        }
        OrionUnifiedSearchEngine(listOf(first, second)).use { engine ->
            val result = engine.search("télécommunication", 5)
            assertEquals(3, result.size)
            assertEquals(1, result.count { it.source == "https://example.org/a" })
        }
    }

    @Test fun isolatesProviderFailureAndKeepsHealthyResults() {
        val failing = OrionSearchProvider { _, _ -> error("provider unavailable") }
        val healthy = OrionSearchProvider { _, _ ->
            listOf(OrionKnowledgeItem("Résultat", "Contenu utile", "https://example.org/ok"))
        }
        OrionUnifiedSearchEngine(listOf(failing, healthy)).use { engine ->
            val result = engine.search("utile", 5)
            assertEquals(1, result.size)
            assertTrue(result.first().content.contains("utile"))
        }
    }
}
