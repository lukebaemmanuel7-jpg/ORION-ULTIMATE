package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionCoreEvidenceIntegrationTest {
    @Test
    fun evidenceVerifierDoesNotAggregateDifferentPropositions() {
        val sourceA = OrionEvidenceSource(
            uri = "https://a.example/fact",
            publisher = "Publisher A",
            kind = OrionSourceKind.OFFICIAL,
            retrievedAtMillis = 1L
        )
        val sourceB = OrionEvidenceSource(
            uri = "https://b.example/fact",
            publisher = "Publisher B",
            kind = OrionSourceKind.PRIMARY,
            retrievedAtMillis = 2L
        )
        val assessment = OrionCore(UnavailableOrionModelGateway).assessEvidence(
            listOf(
                OrionEvidenceClaim("claim-a", "La Terre est ronde", true, sourceA, "Extrait A", 1.0),
                OrionEvidenceClaim("claim-b", "La Lune est un satellite", true, sourceB, "Extrait B", 1.0)
            )
        )

        assertEquals(OrionEvidenceVerdict.INSUFFICIENT, assessment.verdict)
        assertTrue(assessment.explanation.contains("affirmations différentes"))
        assertEquals(0.0, assessment.supportScore, 0.0)
    }

    @Test
    fun evidenceVerifierTreatsAccentAndWhitespaceVariantsAsSameProposition() {
        val sourceA = OrionEvidenceSource(
            uri = "https://a.example/fact",
            publisher = "Publisher A",
            kind = OrionSourceKind.OFFICIAL,
            retrievedAtMillis = 1L
        )
        val sourceB = OrionEvidenceSource(
            uri = "https://b.example/fact",
            publisher = "Publisher B",
            kind = OrionSourceKind.ACADEMIC,
            retrievedAtMillis = 2L
        )
        val assessment = OrionCore(UnavailableOrionModelGateway).assessEvidence(
            listOf(
                OrionEvidenceClaim("claim-a", "La télécommunication est utile", true, sourceA, "Extrait A", 0.8),
                OrionEvidenceClaim("claim-b", "la telecommunication   est utile", true, sourceB, "Extrait B", 0.8)
            )
        )

        assertEquals(OrionEvidenceVerdict.SUPPORTED, assessment.verdict)
        assertEquals(2, assessment.independentSupporters)
    }

    @Test
    fun publisherGroupWhitespaceAndCaseDoNotInflateIndependentSupport() {
        val first = OrionEvidenceSource(
            uri = "https://publisher.example/a",
            publisher = "Publisher A",
            kind = OrionSourceKind.OFFICIAL,
            retrievedAtMillis = 10L,
            independentGroup = "  MEDIA GROUP  "
        )
        val syndicated = OrionEvidenceSource(
            uri = "https://publisher.example/b",
            publisher = "Publisher A",
            kind = OrionSourceKind.NEWS,
            retrievedAtMillis = 11L,
            independentGroup = "media group"
        )
        val assessment = OrionEvidenceVerifier.assess(
            listOf(
                OrionEvidenceClaim("a", "Une proposition", true, first, "Extrait A", 0.9),
                OrionEvidenceClaim("b", "Une proposition", true, syndicated, "Extrait B", 1.0)
            )
        )

        assertEquals(1, assessment.independentSupporters)
        assertEquals(1, assessment.sourceCount)
    }

    @Test
    fun evidenceSourceRejectsPublicationAfterRetrieval() {
        var rejected = false
        try {
            OrionEvidenceSource(
                uri = "https://publisher.example/future",
                publisher = "Publisher",
                kind = OrionSourceKind.OFFICIAL,
                publishedAtMillis = 20L,
                retrievedAtMillis = 10L
            )
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun evidenceSourceRejectsCredentialsEmbeddedInUrl() {
        var rejected = false
        try {
            OrionEvidenceSource(
                uri = "https://user:secret@publisher.example/fact",
                publisher = "Publisher",
                kind = OrionSourceKind.OFFICIAL,
                retrievedAtMillis = 10L
            )
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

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
    fun coreRunsClaimLevelReviewAndDisclosesItsBoundedVerdict() {
        val search = object : OrionSearchProvider {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem(
                    "Rapport Apollo",
                    "La mission Apollo 11 a atterri sur la Lune en 1969.",
                    "https://origin.example/report"
                )
            ).take(limit)
        }
        val reviewer = OrionIndependentClaimReview(
            evidenceProvider = OrionClaimEvidenceProvider { candidate, _ ->
                listOf(
                    OrionRetrievedClaimEvidence(
                        OrionEvidenceSource("https://a.example/fact", "A", OrionSourceKind.OFFICIAL,
                            retrievedAtMillis = 100L, independentGroup = "a"),
                        "A", "La mission Apollo 11 a atterri sur la Lune en 1969.",
                        "La mission Apollo 11 a atterri sur la Lune en 1969."
                    ),
                    OrionRetrievedClaimEvidence(
                        OrionEvidenceSource("https://b.example/fact", "B", OrionSourceKind.ACADEMIC,
                            retrievedAtMillis = 100L, independentGroup = "b"),
                        "B", "La mission Apollo 11 a atterri sur la Lune en 1969.",
                        "La mission Apollo 11 a atterri sur la Lune en 1969."
                    )
                )
            },
            entailmentJudge = OrionSemanticEntailmentJudge { _, _ -> true }
        )
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) =
                    OrionModelResult("Réponse principale.", "test")
            },
            searchProvider = search,
            claimReview = reviewer
        )
        val reply = core.respond("Explique la mission Apollo 11", emptyList())
        assertTrue(reply.sourceCoverage?.claimLevelVerdictAvailable == true)
        assertTrue(reply.text.contains("Évaluation des affirmations consultées"))
        assertTrue(reply.text.contains("STRONGLY_SUPPORTED"))
    }

    @Test
    fun coreAddsRelevantInitiativeForProjectRequestsOnly() {
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) =
                    OrionModelResult("Voici une première proposition.", "test")
            }
        )
        val projectReply = core.respond("Aide-moi à organiser ce projet en étapes.", emptyList())
        assertTrue(projectReply.text.contains("Prochaine(s) étape(s) possible(s)"))
        val greetingReply = core.respond("Bonjour", emptyList())
        assertTrue(!greetingReply.text.contains("Prochaine(s) étape(s) possible(s)"))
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
