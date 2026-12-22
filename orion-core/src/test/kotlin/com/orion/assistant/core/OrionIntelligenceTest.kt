package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

class OrionIntelligenceTest {
    @Test fun memoryDetectsContradictionsAndDuplicates() {
        val memory = OrionIntelligentMemory(clockMillis = { 100L })
        val first = memory.remember("ORION", "network", "enabled", "Network is enabled", "user")
        val duplicate = memory.remember("orion", "network", "enabled", "same fact", "user")
        val conflict = memory.remember("ORION", "network", "disabled", "Network is disabled", "device")
        assertEquals(OrionMemoryRelation.NEW, first.relation)
        assertEquals(OrionMemoryRelation.DUPLICATE, duplicate.relation)
        assertEquals(OrionMemoryRelation.CONTRADICTION, conflict.relation)
        assertEquals(1, memory.conflicts().size)
    }

    @Test fun lexicalFallbackRanksRelevantMemory() {
        val memory = OrionIntelligentMemory()
        memory.remember("Android permissions", "microphone", "granted", "Audio access granted", "system")
        memory.remember("Weather", "forecast", "sunny", "Tomorrow is sunny", "web")
        val hits = memory.search("microphone Android")
        assertEquals(1, hits.size)
        assertTrue(hits.first().score > 0.0)
        assertFalse(hits.first().semantic)
    }

    @Test fun evidenceVerifierDeduplicatesSyndicatedSourcesAndFlagsDispute() {
        fun source(url: String, publisher: String, group: String) =
            OrionEvidenceSource(url, publisher, OrionSourceKind.OFFICIAL, retrievedAtMillis = 1L, independentGroup = group)
        val claims = listOf(
            OrionEvidenceClaim("1", "claim", true, source("https://a.example", "A", "wire"), "supports", 0.9),
            OrionEvidenceClaim("2", "claim", true, source("https://b.example", "B", "wire"), "syndicated", 0.8),
            OrionEvidenceClaim("3", "claim", false, source("https://c.example", "C", "counter"), "opposes", 0.9)
        )
        val result = OrionEvidenceVerifier.assess(claims)
        assertEquals(1, result.independentSupporters)
        assertEquals(1, result.independentOpponents)
        assertEquals(OrionEvidenceVerdict.DISPUTED, result.verdict)
    }

    @Test fun emptyEvidenceIsInsufficient() {
        assertEquals(OrionEvidenceVerdict.INSUFFICIENT, OrionEvidenceVerifier.assess(emptyList()).verdict)
    }
}
