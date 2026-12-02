package com.orion.assistant.core

import java.net.URI
import java.util.Locale

enum class OrionSourceKind { PRIMARY, OFFICIAL, ACADEMIC, NEWS, REFERENCE, UNKNOWN }

data class OrionEvidenceSource(
    val uri: String,
    val publisher: String,
    val kind: OrionSourceKind,
    val publishedAtMillis: Long? = null,
    val retrievedAtMillis: Long,
    val independentGroup: String = publisher.lowercase(Locale.ROOT).trim()
) {
    init {
        require(uri.isNotBlank() && publisher.isNotBlank() && independentGroup.isNotBlank())
        require(retrievedAtMillis >= 0L) { "Retrieval timestamp cannot be negative." }
        require(publishedAtMillis == null || publishedAtMillis >= 0L) {
            "Publication timestamp cannot be negative."
        }
        require(publishedAtMillis == null || publishedAtMillis <= retrievedAtMillis) {
            "A source cannot be published after it was retrieved."
        }
        val parsed = URI(uri)
        require(parsed.scheme?.lowercase(Locale.ROOT) in setOf("https", "http")) {
            "Source URI must use HTTP(S)."
        }
        require(parsed.host != null && parsed.userInfo == null) {
            "Source URI must contain a host and must not embed credentials."
        }
    }
}

data class OrionEvidenceClaim(
    val claimId: String,
    val proposition: String,
    val supports: Boolean,
    val source: OrionEvidenceSource,
    val excerpt: String,
    val confidence: Double = 0.5
) {
    init {
        require(claimId.isNotBlank() && proposition.isNotBlank())
        require(excerpt.isNotBlank() && confidence in 0.0..1.0)
    }
}

enum class OrionEvidenceVerdict { STRONGLY_SUPPORTED, SUPPORTED, DISPUTED, INSUFFICIENT }

data class OrionEvidenceAssessment(
    val verdict: OrionEvidenceVerdict,
    val supportScore: Double,
    val oppositionScore: Double,
    val independentSupporters: Int,
    val independentOpponents: Int,
    val sourceCount: Int,
    val explanation: String
)

/**
 * Deterministic evidence accounting, not an internet crawler or truth oracle.
 * Independent publisher groups are counted once to reduce syndication inflation.
 */
object OrionEvidenceVerifier {
    fun assess(claims: List<OrionEvidenceClaim>): OrionEvidenceAssessment {
        if (claims.isEmpty()) return OrionEvidenceAssessment(
            OrionEvidenceVerdict.INSUFFICIENT, 0.0, 0.0, 0, 0, 0,
            "Aucune source vérifiable n'a été fournie."
        )
        val propositions = claims.map { normalizeProposition(it.proposition) }.distinct()
        if (propositions.size != 1) return OrionEvidenceAssessment(
            OrionEvidenceVerdict.INSUFFICIENT, 0.0, 0.0, 0, 0, claims.size,
            "Plusieurs affirmations différentes ont été mélangées. Évalue chaque affirmation séparément."
        )
        // Normalize publisher-group identifiers before deduplication so case and
        // accidental surrounding whitespace cannot inflate independent support.
        val deduped = claims.groupBy {
            it.source.independentGroup.trim().lowercase(Locale.ROOT) to it.supports
        }.values.map { group ->
            group.maxBy { it.confidence * sourceWeight(it.source.kind) }
        }
        val support = deduped.filter { it.supports }
        val oppose = deduped.filterNot { it.supports }
        val supportScore = support.sumOf { it.confidence * sourceWeight(it.source.kind) }
        val opposeScore = oppose.sumOf { it.confidence * sourceWeight(it.source.kind) }
        val verdict = when {
            supportScore == 0.0 && opposeScore == 0.0 -> OrionEvidenceVerdict.INSUFFICIENT
            supportScore > 0.0 && opposeScore > 0.0 &&
                minOf(supportScore, opposeScore) / maxOf(supportScore, opposeScore) >= 0.45 ->
                OrionEvidenceVerdict.DISPUTED
            supportScore >= 2.0 && supportScore >= opposeScore * 2.5 ->
                OrionEvidenceVerdict.STRONGLY_SUPPORTED
            supportScore > opposeScore -> OrionEvidenceVerdict.SUPPORTED
            else -> OrionEvidenceVerdict.DISPUTED
        }
        val explanation = when (verdict) {
            OrionEvidenceVerdict.STRONGLY_SUPPORTED -> "Plusieurs sources indépendantes et pondérées soutiennent l'affirmation."
            OrionEvidenceVerdict.SUPPORTED -> "Les éléments fournis soutiennent davantage l'affirmation, sans preuve définitive."
            OrionEvidenceVerdict.DISPUTED -> "Les sources fournies se contredisent ou ne permettent pas de trancher."
            OrionEvidenceVerdict.INSUFFICIENT -> "Les éléments fournis ne suffisent pas à évaluer l'affirmation."
        }
        return OrionEvidenceAssessment(
            verdict, supportScore, opposeScore, support.size, oppose.size,
            deduped.map { it.source.uri }.distinct().size, explanation
        )
    }

    private fun normalizeProposition(value: String): String =
        java.text.Normalizer.normalize(value.trim().lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun sourceWeight(kind: OrionSourceKind): Double = when (kind) {
        OrionSourceKind.PRIMARY -> 1.25
        OrionSourceKind.OFFICIAL -> 1.15
        OrionSourceKind.ACADEMIC -> 1.15
        OrionSourceKind.NEWS -> 1.0
        OrionSourceKind.REFERENCE -> 0.9
        OrionSourceKind.UNKNOWN -> 0.6
    }
}
