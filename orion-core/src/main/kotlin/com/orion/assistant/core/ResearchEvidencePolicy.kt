package com.orion.assistant.core

import java.net.URI
import java.util.Locale

/**
 * Conservative evidence-quality signals for search snippets.
 *
 * This is not fact verification: domain diversity and publication dates are
 * heuristics only. A caller must keep the source links visible to the user.
 */
enum class ResearchEvidenceLevel { INSUFFICIENT, SINGLE_DOMAIN, MULTIPLE_DOMAINS }

enum class ResearchFreshness { CURRENT_ENOUGH, STALE, MIXED, UNDATED, UNKNOWN }

data class ResearchEvidenceAssessment(
    val level: ResearchEvidenceLevel,
    val distinctHosts: Int,
    val distinctProviders: Int,
    val resultCount: Int,
    val freshness: ResearchFreshness,
    val newestPublicationEpochMillis: Long?,
    val warnings: List<String>
)

object ResearchEvidencePolicy {
    fun assess(
        query: String,
        results: List<RankedResearchResult>,
        nowEpochMillis: Long,
        maxAgeMillis: Long = maxAgeFor(query)
    ): ResearchEvidenceAssessment {
        require(nowEpochMillis >= 0L)
        require(maxAgeMillis > 0L)
        val bounded = results.take(20)
        val hosts = bounded.mapNotNull { result ->
            runCatching { URI(result.canonicalUrl).host?.lowercase(Locale.ROOT) }.getOrNull()
        }.toSet()
        val providers = bounded.map { it.providerId.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }.toSet()
        val dates = bounded.mapNotNull { it.publishedAtEpochMillis?.takeIf { date -> date >= 0L } }
        val newest = dates.maxOrNull()
        val oldest = dates.minOrNull()
        val hasUndated = dates.size < bounded.size
        val hasFutureDate = dates.any { it > nowEpochMillis + 5 * 60_000L }
        val staleCount = dates.count { nowEpochMillis - it > maxAgeMillis }
        val currentCount = dates.size - staleCount
        val freshness = when {
            bounded.isEmpty() -> ResearchFreshness.UNKNOWN
            hasFutureDate -> ResearchFreshness.UNKNOWN
            dates.isEmpty() -> ResearchFreshness.UNDATED
            hasUndated || (staleCount > 0 && currentCount > 0) -> ResearchFreshness.MIXED
            staleCount == dates.size -> ResearchFreshness.STALE
            else -> ResearchFreshness.CURRENT_ENOUGH
        }
        val level = when {
            hosts.size >= 2 -> ResearchEvidenceLevel.MULTIPLE_DOMAINS
            hosts.size == 1 -> ResearchEvidenceLevel.SINGLE_DOMAIN
            else -> ResearchEvidenceLevel.INSUFFICIENT
        }
        val warnings = buildList {
            if (bounded.isEmpty()) add("Aucune source exploitable.")
            if (hosts.size < 2 && bounded.isNotEmpty()) add("Une seule origine de domaine : corroboration insuffisante.")
            if (providers.size < 2 && bounded.isNotEmpty()) add("Les résultats ne proviennent pas de plusieurs fournisseurs indépendants.")
            if (freshness == ResearchFreshness.UNDATED) add("Date de publication non disponible : fraîcheur non vérifiable.")
            if (freshness == ResearchFreshness.STALE) add("Les publications disponibles dépassent la fenêtre de fraîcheur demandée.")
            if (freshness == ResearchFreshness.MIXED) add("Les sources ont des dates de fraîcheur mélangées ou certaines dates sont absentes.")
            if (freshness == ResearchFreshness.UNKNOWN) add("La fraîcheur des sources ne peut pas être déterminée.")
        }
        return ResearchEvidenceAssessment(level, hosts.size, providers.size, bounded.size, freshness, newest, warnings)
    }

    fun maxAgeFor(query: String): Long {
        val text = query.lowercase(Locale.ROOT)
        val tokens = text.split(Regex("[^\\p{L}\\p{N}]+")).toSet()
        return when {
            tokens.any { it in setOf("today", "aujourd", "breaking", "urgent", "cours", "prix", "weather", "meteo", "météo") } ->
                24 * 60 * 60_000L
            tokens.any { it in setOf("latest", "dernier", "derniere", "recent", "actualité", "actualites", "news", "version") } ->
                7 * 24 * 60 * 60_000L
            else -> 365 * 24 * 60 * 60_000L
        }
    }
}
