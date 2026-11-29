package com.orion.assistant.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

enum class OrionLearningConfidence { LIMITED, CORROBORATED, STRONG }
enum class OrionLearningStatus { REVIEW_REQUIRED, STORED, REJECTED, STORAGE_FAILED }

data class OrionLearningCandidate(
    val title: String,
    val summary: String,
    val sourceUrl: String,
    val providerId: String,
    val relevance: Double,
    val collectedAtEpochMillis: Long,
    val publishedAtEpochMillis: Long? = null
)

data class OrionLearningRecord(
    val title: String,
    val summary: String,
    val canonicalSourceUrl: String,
    val providerId: String,
    val contentFingerprint: String,
    val confidence: OrionLearningConfidence,
    val collectedAtEpochMillis: Long,
    val publishedAtEpochMillis: Long?
)

data class OrionLearningResult(
    val status: OrionLearningStatus,
    val record: OrionLearningRecord?,
    val reason: String
)

fun interface OrionLearningSink {
    /** Implementations must deduplicate by fingerprint and persist provenance atomically. */
    fun save(record: OrionLearningRecord): Boolean
}

/**
 * Controlled knowledge acquisition. Evidence scores are provenance signals, not
 * proof of truth. Persistence requires explicit selection or an explicit auto-save setting.
 */
class OrionLearningEngine(private val sink: OrionLearningSink) {
    fun acquire(
        result: RankedResearchResult,
        evidence: ResearchEvidenceAssessment,
        explicitlySelected: Boolean,
        autoSaveEnabled: Boolean,
        nowEpochMillis: Long
    ): OrionLearningResult = acquire(
        OrionLearningCandidate(
            title = result.title,
            summary = result.snippet,
            sourceUrl = result.canonicalUrl,
            providerId = result.providerId,
            relevance = result.relevance,
            collectedAtEpochMillis = result.collectedAtEpochMillis,
            publishedAtEpochMillis = result.publishedAtEpochMillis
        ),
        evidence,
        explicitlySelected,
        autoSaveEnabled,
        nowEpochMillis
    )

    fun acquire(
        candidate: OrionLearningCandidate,
        evidence: ResearchEvidenceAssessment,
        explicitlySelected: Boolean,
        autoSaveEnabled: Boolean,
        nowEpochMillis: Long
    ): OrionLearningResult {
        val source = ResearchSourceUrlPolicy.canonicalize(candidate.sourceUrl)
        val latestAllowedPublication = if (nowEpochMillis > Long.MAX_VALUE - FUTURE_DATE_TOLERANCE_MS)
            Long.MAX_VALUE else nowEpochMillis + FUTURE_DATE_TOLERANCE_MS
        if (candidate.title.isBlank() || candidate.title.length > 240 ||
            candidate.summary.isBlank() || candidate.summary.length > MAX_SUMMARY_CHARS ||
            source == null || candidate.providerId.isBlank() || candidate.providerId.length > 80 ||
            !candidate.relevance.isFinite() || candidate.relevance !in 0.25..1.0 ||
            candidate.collectedAtEpochMillis <= 0L || candidate.collectedAtEpochMillis > nowEpochMillis ||
            candidate.publishedAtEpochMillis?.let { it < 0L || it > latestAllowedPublication } == true ||
            evidence.resultCount !in 1..20 || evidence.distinctHosts !in 1..evidence.resultCount ||
            evidence.distinctProviders !in 1..evidence.resultCount ||
            (evidence.level == ResearchEvidenceLevel.MULTIPLE_DOMAINS && evidence.distinctHosts < 2) ||
            (evidence.level == ResearchEvidenceLevel.SINGLE_DOMAIN && evidence.distinctHosts != 1) ||
            (evidence.level == ResearchEvidenceLevel.INSUFFICIENT && evidence.distinctHosts != 0)
        ) {
            return OrionLearningResult(OrionLearningStatus.REJECTED, null, "Candidat ou provenance invalide.")
        }
        val confidence = when {
            evidence.level == ResearchEvidenceLevel.MULTIPLE_DOMAINS &&
                evidence.distinctProviders >= 2 &&
                evidence.freshness == ResearchFreshness.CURRENT_ENOUGH -> OrionLearningConfidence.STRONG
            evidence.distinctHosts >= 2 || evidence.distinctProviders >= 2 -> OrionLearningConfidence.CORROBORATED
            else -> OrionLearningConfidence.LIMITED
        }
        val fingerprint = sha256(candidate.title.trim() + "\n" + candidate.summary.trim())
        val record = OrionLearningRecord(
            candidate.title.trim(), candidate.summary.trim(), source, candidate.providerId.trim(),
            fingerprint, confidence, candidate.collectedAtEpochMillis, candidate.publishedAtEpochMillis
        )
        if (!explicitlySelected && !autoSaveEnabled) {
            return OrionLearningResult(
                OrionLearningStatus.REVIEW_REQUIRED, record,
                "Connaissance préparée avec provenance; sélection explicite requise avant mémorisation."
            )
        }
        val saved = runCatching { sink.save(record) }.getOrDefault(false)
        return if (saved) OrionLearningResult(
            OrionLearningStatus.STORED, record,
            "Connaissance mémorisée avec empreinte et provenance; le niveau de corroboration reste indicatif."
        ) else OrionLearningResult(
            OrionLearningStatus.STORAGE_FAILED, record, "Échec de mémorisation; aucune réussite n'est annoncée."
        )
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        const val MAX_SUMMARY_CHARS = 5_000
        const val FUTURE_DATE_TOLERANCE_MS = 5 * 60_000L
    }
}
