package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

class ResearchEvidencePolicyTest {
    @Test fun distinguishesOneDomainFromMultipleDomains() {
        val one = RankedResearchResult("https://example.org/a", "https://example.org/a", "A", "snippet", "provider-a", .8, "a", 1000, 900)
        val two = one.copy(canonicalUrl = "https://example.net/b", originalUrl = "https://example.net/b", providerId = "provider-b")
        assertEquals(ResearchEvidenceLevel.SINGLE_DOMAIN, ResearchEvidencePolicy.assess("topic", listOf(one), 1000).level)
        assertEquals(ResearchEvidenceLevel.MULTIPLE_DOMAINS, ResearchEvidencePolicy.assess("topic", listOf(one, two), 1000).level)
    }

    @Test fun reportsUndatedStaleAndFuturePublicationDates() {
        val base = RankedResearchResult("https://example.org/a", "https://example.org/a", "A", "snippet", "provider", .8, "a", 10_000, null)
        assertEquals(ResearchFreshness.UNDATED, ResearchEvidencePolicy.assess("today price", listOf(base), 10_000).freshness)
        assertEquals(ResearchFreshness.STALE, ResearchEvidencePolicy.assess("today price", listOf(base.copy(publishedAtEpochMillis = 1)), 10_000, 100).freshness)
        assertEquals(ResearchFreshness.UNKNOWN, ResearchEvidencePolicy.assess("topic", listOf(base.copy(publishedAtEpochMillis = 400_000)), 10_000).freshness)
    }

    @Test fun mixedFreshnessIsNotCollapsedToTheNewestDate() {
        val base = RankedResearchResult("https://example.org/a", "https://example.org/a", "A", "snippet", "provider", .8, "a", 10_000, 9_900)
        val stale = base.copy(canonicalUrl = "https://example.net/b", publishedAtEpochMillis = 1)
        val result = ResearchEvidencePolicy.assess("today price", listOf(base, stale), 10_000, 100)
        assertEquals(ResearchFreshness.MIXED, result.freshness)
        assertTrue(result.warnings.isNotEmpty())
    }

    @Test fun emptyEvidenceIsNeverPresentedAsVerified() {
        val result = ResearchEvidencePolicy.assess("topic", emptyList(), 1_000)
        assertEquals(ResearchEvidenceLevel.INSUFFICIENT, result.level)
        assertEquals(ResearchFreshness.UNKNOWN, result.freshness)
        assertTrue(result.warnings.isNotEmpty())
    }

    @Test fun freshnessWindowsAreShorterForTimeSensitiveQueries() {
        assertTrue(ResearchEvidencePolicy.maxAgeFor("prix actuel") < ResearchEvidencePolicy.maxAgeFor("histoire antique"))
    }
}
