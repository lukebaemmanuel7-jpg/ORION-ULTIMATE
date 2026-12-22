package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

class OrionIndependentClaimReviewTest {
    private fun source(host: String, group: String = host) = OrionEvidenceSource(
        "https://$host/fact", host, OrionSourceKind.OFFICIAL,
        retrievedAtMillis = 100L, independentGroup = group
    )

    private val candidate = OrionWebClaimCandidate(
        "c-1", "Le système traite 20 requêtes par seconde.",
        "Le système traite 20 requêtes par seconde.",
        "https://origin.example/report", "Rapport"
    )

    @Test fun reviewsEveryCandidateSeparatelyAndRequiresIndependentGroups() {
        val provider = OrionClaimEvidenceProvider { item, _ ->
            listOf(
                OrionRetrievedClaimEvidence(source("a.example"), "A",
                    "La mesure indique 20 requêtes par seconde.", "20 requêtes par seconde."),
                OrionRetrievedClaimEvidence(source("b.example"), "B",
                    "Le débit mesuré est de 20 requêtes par seconde.", "20 requêtes par seconde.")
            )
        }
        val review = OrionIndependentClaimReview(provider, OrionSemanticEntailmentJudge { _, _ -> true })
        val results = review.review(listOf(candidate, candidate.copy(candidateId = "c-2")))
        assertEquals(2, results.size)
        assertEquals(setOf("c-1", "c-2"), results.map { it.candidateId }.toSet())
        assertEquals(2, results.first().assessment.independentSupporters)
    }

    @Test fun syndicatedSourcesDoNotCountAsIndependentConfirmation() {
        val provider = OrionClaimEvidenceProvider { _, _ ->
            listOf(
                OrionRetrievedClaimEvidence(source("a.example", "same-group"), "A",
                    "Le chiffre est 20.", "Le chiffre est 20."),
                OrionRetrievedClaimEvidence(source("b.example", "same-group"), "B",
                    "Le chiffre est 20.", "Le chiffre est 20.")
            )
        }
        val result = OrionIndependentClaimReview(
            provider, OrionSemanticEntailmentJudge { _, _ -> true }
        ).review(listOf(candidate)).single()
        assertEquals(OrionEvidenceVerdict.INSUFFICIENT, result.assessment.verdict)
    }

    @Test fun fabricatedExcerptAndOriginalSourceAreRejected() {
        val provider = OrionClaimEvidenceProvider { _, _ ->
            listOf(
                OrionRetrievedClaimEvidence(source("a.example"), "A", "Texte sans citation.", "Citation inventée."),
                OrionRetrievedClaimEvidence(source("origin.example"), "Original", "Texte.", "Texte.")
            )
        }
        val result = OrionIndependentClaimReview(
            provider, OrionSemanticEntailmentJudge { _, _ -> true }
        ).review(listOf(candidate)).single()
        assertEquals(0, result.reviewedEvidenceCount)
        assertEquals(OrionEvidenceVerdict.INSUFFICIENT, result.assessment.verdict)
    }

    @Test fun ambiguousJudgeResultIsNotConvertedIntoSupport() {
        val provider = OrionClaimEvidenceProvider { _, _ ->
            listOf(
                OrionRetrievedClaimEvidence(source("a.example"), "A", "Citation exacte.", "Citation exacte."),
                OrionRetrievedClaimEvidence(source("b.example"), "B", "Autre citation exacte.", "Autre citation exacte.")
            )
        }
        val result = OrionIndependentClaimReview(
            provider, OrionSemanticEntailmentJudge { _, _ -> null }
        ).review(listOf(candidate)).single()
        assertEquals(0, result.reviewedEvidenceCount)
        assertEquals(OrionEvidenceVerdict.INSUFFICIENT, result.assessment.verdict)
    }
}
