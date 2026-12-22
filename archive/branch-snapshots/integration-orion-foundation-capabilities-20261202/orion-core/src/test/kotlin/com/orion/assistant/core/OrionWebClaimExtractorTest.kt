package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionWebClaimExtractorTest {
    @Test fun extractsBoundedCandidatesWithVerbatimTraceableExcerpts() {
        val candidates = OrionWebClaimExtractor.extract(listOf(
            OrionKnowledgeItem("Rapport technique",
                "Le rapport a été publié en 2025 et décrit 12 systèmes déployés. Les équipes ont évalué les performances sur plusieurs mois.",
                "https://example.org/report#section")
        ))
        assertEquals(2, candidates.size)
        assertEquals(candidates[0].proposition, candidates[0].exactExcerpt)
        assertEquals("https://example.org/report", candidates[0].sourceUri)
        assertTrue(candidates.all { it.sourceTitle == "Rapport technique" })
    }

    @Test fun extractionIsReachableThroughTheSingleCore() {
        val core = OrionCore(UnavailableOrionModelGateway)
        val candidates = core.extractWebClaimCandidates(listOf(
            OrionKnowledgeItem("Source", "Le service traite 24 demandes par seconde en 2025.", "https://example.org/metrics")
        ))
        assertEquals(1, candidates.size)
        assertEquals("https://example.org/metrics", candidates.single().sourceUri)
    }

    @Test fun rejectsCredentialUrlsAndNonWebSources() {
        val items = listOf(
            OrionKnowledgeItem("Secret", "Une phrase suffisamment longue pour être candidate.", "https://user:pass@example.org/a"),
            OrionKnowledgeItem("Local", "Une phrase suffisamment longue pour être candidate.", "file:///tmp/a"),
            OrionKnowledgeItem("No source", "Une phrase suffisamment longue pour être candidate.", null)
        )
        assertTrue(OrionWebClaimExtractor.extract(items).isEmpty())
    }

    @Test fun extractionDoesNotInventSupportVerdictsOrExceedRequestedBound() {
        val text = (1..100).joinToString(" ") { "Le système contient exactement $it modules et fonctionne depuis 2024." }
        val candidates = OrionWebClaimExtractor.extract(
            listOf(OrionKnowledgeItem("Catalogue", text, "https://example.org/catalogue")),
            maxCandidates = 3
        )
        assertEquals(3, candidates.size)
        assertFalse(candidates.any { it.proposition.contains("SUPPORTED") })
    }
}
