package com.orion.assistant.core

import com.orion.assistant.core.OrionUnifiedSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionUnifiedSearchEngineTest {
    @Test fun combinesProvidersAndDeduplicatesBySource() {
        val first = object : OrionSearchProvider {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem("Télécommunication", "Réseaux et transmission", "https://example.org/a"),
                OrionKnowledgeItem("Autre", "Information complémentaire", "https://example.org/b")
            )
        }
        val second = object : OrionSearchProvider {
            override fun search(query: String, limit: Int) = listOf(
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

    @Test fun rejectsMissingAndNonHttpSourcesBeforeReturningReferences() {
        val provider = object : OrionSearchProvider {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem("Sans source", "Contenu sans URL"),
                OrionKnowledgeItem("Schéma dangereux", "Contenu", "javascript:alert(1)"),
                OrionKnowledgeItem("URL malformée", "Contenu", "https:///missing-host"),
                OrionKnowledgeItem("Source valide", "Contenu utile", "https://example.org/article#section")
            )
        }
        OrionUnifiedSearchEngine(listOf(provider)).use { engine ->
            val result = engine.search("contenu", 5)
            assertEquals(1, result.size)
            assertEquals("Source valide", result.single().title)
        }
    }

    @Test fun deduplicatesEquivalentHttpSourcesIgnoringFragmentAndDefaultPort() {
        val provider = object : OrionSearchProvider {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem("Premier", "Contenu", "HTTPS://Example.org:443/article#one"),
                OrionKnowledgeItem("Doublon", "Autre contenu", "https://example.org/article#two")
            )
        }
        OrionUnifiedSearchEngine(listOf(provider)).use { engine ->
            assertEquals(1, engine.search("contenu", 5).size)
        }
    }

    @Test fun isolatesProviderFailureAndKeepsHealthyResults() {
        val failing = object : OrionSearchProvider {
            override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
                error("provider unavailable")
        }
        val healthy = object : OrionSearchProvider {
            override fun search(query: String, limit: Int) =
                listOf(OrionKnowledgeItem("Résultat", "Contenu utile", "https://example.org/ok"))
        }
        OrionUnifiedSearchEngine(listOf(failing, healthy)).use { engine ->
            val result = engine.search("utile", 5)
            assertEquals(1, result.size)
            assertTrue(result.first().content.contains("utile"))
        }
    }
}
