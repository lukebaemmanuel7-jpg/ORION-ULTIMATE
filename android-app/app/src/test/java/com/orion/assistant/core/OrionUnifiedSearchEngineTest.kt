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

    @Test fun serializesProviderCallsInsteadOfRunningThemInParallel() {
        val active = java.util.concurrent.atomic.AtomicInteger(0)
        val peak = java.util.concurrent.atomic.AtomicInteger(0)
        val firstEntered = java.util.concurrent.CountDownLatch(1)
        val releaseFirst = java.util.concurrent.CountDownLatch(1)
        fun provider(block: () -> Unit) = object : OrionSearchProvider {
            override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                val current = active.incrementAndGet()
                peak.updateAndGet { previous -> maxOf(previous, current) }
                try {
                    block()
                    return listOf(OrionKnowledgeItem("Result", "Content", "https://example.org/result"))
                } finally {
                    active.decrementAndGet()
                }
            }
        }
        val first = provider {
            firstEntered.countDown()
            check(releaseFirst.await(2, java.util.concurrent.TimeUnit.SECONDS))
        }
        val second = provider { }
        OrionUnifiedSearchEngine(listOf(first, second)).use { engine ->
            val worker = Thread { engine.search("serial query", 5) }
            worker.start()
            assertTrue(firstEntered.await(1, java.util.concurrent.TimeUnit.SECONDS))
            Thread.sleep(60)
            assertEquals(1, peak.get())
            releaseFirst.countDown()
            worker.join(2_000)
            assertEquals(1, peak.get())
        }
    }

    @Test fun rejectsCredentialBearingSourceUrls() {
        val provider = object : OrionSearchProvider {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem("Credential URL", "Should be rejected", "https://user:password@example.org/private"),
                OrionKnowledgeItem("Safe URL", "Should remain", "https://example.org/public")
            )
        }
        OrionUnifiedSearchEngine(listOf(provider)).use { engine ->
            val result = engine.search("credential", 5)
            assertEquals(listOf("Safe URL"), result.map { it.title })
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
