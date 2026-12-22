package com.orion.assistant.core

/**
 * Network retrieval and semantic entailment are explicit ports. A model's
 * self-review is not treated as evidence: every verdict must be grounded in
 * source text returned by the evidence provider.
 */
data class OrionRetrievedClaimEvidence(
    val source: OrionEvidenceSource,
    val sourceTitle: String,
    val fullText: String,
    val excerpt: String
)

fun interface OrionClaimEvidenceProvider {
    fun retrieve(candidate: OrionWebClaimCandidate, limit: Int): List<OrionRetrievedClaimEvidence>
}

fun interface OrionSemanticEntailmentJudge {
    /** true=supports, false=opposes, null=ambiguous or unrelated. */
    fun assess(proposition: String, exactExcerpt: String): Boolean?
}

data class OrionClaimReviewResult(
    val candidateId: String,
    val proposition: String,
    val assessment: OrionEvidenceAssessment,
    val reviewedEvidenceCount: Int
)

class OrionIndependentClaimReview(
    private val evidenceProvider: OrionClaimEvidenceProvider,
    private val entailmentJudge: OrionSemanticEntailmentJudge,
    private val maxSourcesPerClaim: Int = 8
) {
    init { require(maxSourcesPerClaim in 2..16) }

    fun review(candidates: List<OrionWebClaimCandidate>): List<OrionClaimReviewResult> =
        candidates.take(40).map { candidate ->
            val evidence = runCatching {
                evidenceProvider.retrieve(candidate, maxSourcesPerClaim)
            }.getOrDefault(emptyList()).take(maxSourcesPerClaim)
            val claims = evidence.mapNotNull { item ->
                val excerpt = item.excerpt.trim()
                // A source cannot be used unless the quoted evidence is literally
                // present in the fetched source text; no fabricated quotation.
                if (excerpt.isEmpty() || excerpt.length > 2_000 ||
                    !item.fullText.contains(excerpt, ignoreCase = true) ||
                    item.source.uri == candidate.sourceUri
                ) return@mapNotNull null
                val supports = runCatching {
                    entailmentJudge.assess(candidate.proposition, excerpt)
                }.getOrNull() ?: return@mapNotNull null
                OrionEvidenceClaim(
                    claimId = candidate.candidateId + ":" + item.source.uri.hashCode().toUInt().toString(16),
                    proposition = candidate.proposition,
                    supports = supports,
                    source = item.source,
                    excerpt = excerpt,
                    confidence = 0.75
                )
            }
            val distinctGroups = claims.map { it.source.independentGroup.trim().lowercase() }.distinct().size
            val assessment = if (distinctGroups < 2) {
                OrionEvidenceAssessment(
                    OrionEvidenceVerdict.INSUFFICIENT, 0.0, 0.0,
                    claims.count { it.supports }, claims.count { !it.supports },
                    claims.map { it.source.uri }.distinct().size,
                    "Moins de deux groupes éditoriaux indépendants disposent d'extraits vérifiables."
                )
            } else {
                OrionEvidenceVerifier.assess(claims)
            }
            OrionClaimReviewResult(
                candidate.candidateId, candidate.proposition, assessment, claims.size
            )
        }
}
