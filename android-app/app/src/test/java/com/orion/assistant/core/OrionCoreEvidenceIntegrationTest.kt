package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionCoreEvidenceIntegrationTest {
    @Test
    fun searchReferencesExposeCoverageWithoutInventingClaimVerdicts() {
        val search = object : OrionSearchProvider {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem("Source A", "Résumé A", "https://a.example/article"),
                OrionKnowledgeItem("Source B", "Résumé B", "https://b.example/article")
            ).take(limit)
        }
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) =
                    OrionModelResult("Réponse de test", "test")
            },
            searchProvider = search
        )

        val reply = core.respond("Explique un sujet technique", emptyList())

        assertEquals(2, reply.references.size)
        assertEquals(2, reply.sourceCoverage?.sourceCount)
        assertEquals(2, reply.sourceCoverage?.distinctPublisherHosts)
        assertFalse(reply.sourceCoverage?.claimLevelVerdictAvailable ?: true)
        assertTrue(reply.sourceCoverage?.note?.contains("aucune affirmation") == true)
        assertEquals(
            OrionEvidenceVerdict.INSUFFICIENT,
            core.assessEvidence(emptyList()).verdict
        )
    }

    @Test
    fun explicitTraceableClaimsCanBeAssessedByCoreVerifierPort() {
        val source = OrionEvidenceSource(
            uri = "https://official.example/facts",
            publisher = "Official publisher",
            kind = OrionSourceKind.OFFICIAL,
            retrievedAtMillis = 1L
        )
        val assessment = OrionCore(
            modelGateway = UnavailableOrionModelGateway
        ).assessEvidence(
            listOf(
                OrionEvidenceClaim(
                    claimId = "claim-1",
                    proposition = "A proposition supplied by a trusted extractor",
                    supports = true,
                    source = source,
                    excerpt = "A traceable excerpt from the source",
                    confidence = 0.9
                )
            )
        )

        assertEquals(OrionEvidenceVerdict.SUPPORTED, assessment.verdict)
        assertEquals(1, assessment.independentSupporters)
        assertEquals(0, assessment.independentOpponents)
    }
}
