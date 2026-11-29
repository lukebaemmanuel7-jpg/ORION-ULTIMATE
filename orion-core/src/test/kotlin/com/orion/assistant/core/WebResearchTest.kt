package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

class WebResearchTest {
    @Test fun queryPlannerRemovesResearchCommandAndBoundsInput() {
        assertEquals("la 5G en Afrique", ResearchQueryPlanner.plan("Recherche sur le web : la 5G en Afrique"))
        assertNull(ResearchQueryPlanner.plan("Cherche sur internet"))
        assertNull(ResearchQueryPlanner.plan("x".repeat(500)))
    }

    @Test fun canonicalUrlRejectsUnsafeSchemesAndCredentials() {
        assertNotNull(ResearchSourceUrlPolicy.canonicalize("https://example.org/article?utm_source=x"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("http://example.org"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("file:///etc/passwd"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("https://user:pass@example.org/"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("https://127.0.0.1/private"))
        assertNull(ResearchSourceUrlPolicy.canonicalize("https://localhost/admin"))
    }

    @Test fun canonicalUrlDropsTrackingAndFragment() {
        val result = ResearchSourceUrlPolicy.canonicalize("https://Example.org/path?utm_campaign=a&id=2#section")
        assertEquals("https://example.org/path?id=2", result)
    }

    @Test fun resultsAreBoundedRankedDeduplicatedAndCached() {
        var now = 100_000L
        val provider = WebSearchProvider { _, _ ->
            listOf(
                WebSearchHit("https://example.org/5g?utm_source=x", "5G mobile networks", "5G network deployment and mobile connectivity.", "test"),
                WebSearchHit("https://example.org/5g", "5G mobile networks", "5G network deployment and mobile connectivity.", "test"),
                WebSearchHit("https://example.net/other", "Cooking", "A recipe about vegetables.", "test")
            )
        }
        val service = WebResearchService(provider, clock = { now })
        val first = service.search("5G mobile network")
        assertEquals(2, first.results.size)
        assertTrue(first.results.first().relevance >= first.results.last().relevance)
        assertFalse(first.fromCache)
        assertTrue(service.search("5G mobile network").fromCache)
        now += 400_000L
        assertFalse(service.search("5G mobile network").fromCache)
    }

    @Test fun persistenceRequiresSelectionOrOptInAndRelevance() {
        assertFalse(KnowledgeAcquisitionPolicy.maySave(0.9, false, false))
        assertTrue(KnowledgeAcquisitionPolicy.maySave(0.9, true, false))
        assertTrue(KnowledgeAcquisitionPolicy.maySave(0.9, false, true))
        assertFalse(KnowledgeAcquisitionPolicy.maySave(0.1, true, true))
    }
}
