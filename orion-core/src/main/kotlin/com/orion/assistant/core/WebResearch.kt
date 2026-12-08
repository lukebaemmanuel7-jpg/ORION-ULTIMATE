package com.orion.assistant.core

import java.net.IDN
import java.net.InetAddress
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/** A provider result is untrusted input; the core never fetches its URL automatically. */
data class WebSearchHit(
    val url: String,
    val title: String,
    val snippet: String,
    val providerId: String,
    val publishedAtEpochMillis: Long? = null
)

data class RankedResearchResult(
    val canonicalUrl: String,
    val originalUrl: String,
    val title: String,
    val snippet: String,
    val providerId: String,
    val relevance: Double,
    val contentFingerprint: String,
    val collectedAtEpochMillis: Long,
    val publishedAtEpochMillis: Long?
)

data class WebResearchResponse(
    val query: String,
    val results: List<RankedResearchResult>,
    val fromCache: Boolean,
    val warning: String? = null,
    val evidence: ResearchEvidenceAssessment? = null
)

fun interface WebSearchProvider {
    fun search(query: String, limit: Int): List<WebSearchHit>
}

/**
 * Conservative URL handling for source links. The core does not dereference URLs;
 * any future page-fetch adapter must additionally pin/validate every resolved IP
 * and every redirect target immediately before connecting.
 */
object ResearchSourceUrlPolicy {
    private val trackingKeys = setOf("fbclid", "gclid", "mc_cid", "mc_eid", "ref", "source")
    private val blockedHosts = setOf(
        "localhost", "localhost.localdomain", "metadata.google.internal",
        "duckduckgo.com", "html.duckduckgo.com", "lite.duckduckgo.com", "bing.com", "www.bing.com"
    )

    fun canonicalize(raw: String): String? {
        if (raw.length > 4_096 || raw.any { it.code < 0x20 || it.code == 0x7f }) return null
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if (uri.rawPath.orEmpty().length > 2_048 || uri.rawQuery.orEmpty().length > 1_024) return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null) return null
        val rawHost = uri.host ?: return null
        val host = runCatching { IDN.toASCII(rawHost.lowercase(Locale.ROOT)) }.getOrNull() ?: return null
        if (host.length > 253 || host in blockedHosts || host.endsWith(".localhost") || host.endsWith(".local")) return null
        // Reject IP literals. Search results should identify public DNS names, not internal endpoints.
        if (host.matches(Regex("[0-9.]+")) || host.contains(":")) return null
        if (host.split('.').any { it.isBlank() || it.length > 63 || it.startsWith("-") || it.endsWith("-") }) return null
        val port = if (uri.port == 443 || uri.port == -1) -1 else uri.port
        if (port != -1) return null
        val query = uri.rawQuery.orEmpty().split('&').filter { part ->
            val key = part.substringBefore('=').lowercase(Locale.ROOT)
            !key.startsWith("utm_") && key !in trackingKeys
        }.sorted().joinToString("&").ifBlank { null }
        val path = uri.rawPath.orEmpty().ifBlank { "/" }
        val normalized = "https://$host$path" + (query?.let { "?$it" } ?: "")
        return runCatching { URI(normalized).toASCIIString() }.getOrNull()
    }

    /** Used by a future fetcher after DNS resolution; all answers must be globally routable. */
    fun allResolvedAddressesArePublic(addresses: List<InetAddress>): Boolean =
        addresses.isNotEmpty() && addresses.all(::isGloballyRoutable)

    private fun isGloballyRoutable(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress) return false
        val bytes = address.address.map { it.toInt() and 0xff }
        if (address is Inet4Address) {
            val a = bytes[0]
            val b = bytes[1]
            val c = bytes[2]
            return when {
                a == 0 || a == 10 || a == 127 || a >= 224 -> false
                a == 100 && b in 64..127 -> false
                a == 169 && b == 254 -> false
                a == 172 && b in 16..31 -> false
                a == 192 && (b == 0 || b == 168) -> false
                a == 192 && b == 88 && c == 99 -> false
                a == 198 && b in 18..19 -> false
                a == 198 && b == 51 && c == 100 -> false
                a == 203 && b == 0 && c == 113 -> false
                else -> true
            }
        }
        if (address is Inet6Address) {
            val first = bytes[0]
            val second = bytes[1]
            // Public IPv6 global-unicast space is 2000::/3 only.
            if ((first and 0xe0) != 0x20) return false
            if ((first and 0xfe) == 0xfc) return false
            if (first == 0xfe && (second and 0xc0) == 0x80) return false
            if (first == 0xff) return false
            if (first == 0x20 && second == 0x01 &&
                ((bytes[2] == 0x0d && bytes[3] == 0xb8) ||
                    (bytes[2] == 0x00 && bytes[3] <= 0x01) || (bytes[2] == 0x00 && bytes[3] == 0x20))) return false
            if (first == 0x20 && second == 0x02) return false // 6to4 transition space
            if (first == 0x3f && (second and 0xf0) == 0xf0) return false // documentation range
            if (bytes.all { it == 0 }) return false
            if (bytes.dropLast(1).all { it == 0 } && bytes.last() == 1) return false
        }
        return true
    }
}

object ResearchQueryPlanner {
    private val prefixes = listOf(
        "cherche sur internet", "recherche sur internet", "cherche sur le web",
        "recherche sur le web", "search the web", "look up online", "find online"
    )

    fun plan(raw: String): String? {
        val clean = raw.replace(Regex("(?i)\\bPrécision utilisateur\\s*:\\s*"), " ")
            .replace(Regex("\\s+"), " ").trim().take(1_000)
        val lower = clean.lowercase(Locale.ROOT)
        val query = prefixes.firstOrNull { lower.startsWith(it) }
            ?.let { clean.drop(it.length).trim().trimStart(':', '-', ' ') } ?: clean
        if (query.length !in 2..240) return null
        if (query.any { it.code < 0x20 }) return null
        return query
    }
}

class WebResearchService(
    private val provider: WebSearchProvider,
    private val maxResults: Int = 8,
    private val cacheTtlMillis: Long = 5 * 60 * 1_000L,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private data class CacheEntry(val createdAt: Long, val response: WebResearchResponse)
    private val cache = LinkedHashMap<String, CacheEntry>()

    init {
        require(maxResults in 1..20)
        require(cacheTtlMillis in 10_000L..86_400_000L)
    }

    @Synchronized
    fun search(rawQuery: String): WebResearchResponse {
        val query = ResearchQueryPlanner.plan(rawQuery)
            ?: return WebResearchResponse(rawQuery.take(240), emptyList(), false, "Requête absente ou trop longue.")
        val key = query.lowercase(Locale.ROOT)
        val now = clock().coerceAtLeast(0L)
        cache[key]?.let { entry ->
            if (now >= entry.createdAt && now - entry.createdAt <= cacheTtlMillis) {
                return entry.response.copy(fromCache = true)
            }
            cache.remove(key)
        }
        val hits = runCatching { provider.search(query, maxResults).take(maxResults * 3) }
            .getOrElse { return WebResearchResponse(query, emptyList(), false, "Le fournisseur de recherche est indisponible.") }
        val seenUrls = HashSet<String>()
        val seenContent = HashSet<String>()
        val results = hits.mapNotNull { hit ->
            val canonical = ResearchSourceUrlPolicy.canonicalize(hit.url) ?: return@mapNotNull null
            val title = hit.title.cleanBounded(240)
            val snippet = hit.snippet.cleanBounded(1_200)
            val providerId = hit.providerId.cleanBounded(80)
            if (title.isBlank() || snippet.isBlank() || providerId.isBlank()) return@mapNotNull null
            val contentHash = sha256((title.lowercase(Locale.ROOT) + "\n" + snippet.lowercase(Locale.ROOT)).toByteArray())
            if (!seenUrls.add(canonical) || !seenContent.add(contentHash)) return@mapNotNull null
            RankedResearchResult(
                canonicalUrl = canonical,
                originalUrl = hit.url.take(2_000),
                title = title,
                snippet = snippet,
                providerId = providerId,
                relevance = relevance(query, title, snippet),
                contentFingerprint = contentHash,
                collectedAtEpochMillis = now,
                publishedAtEpochMillis = hit.publishedAtEpochMillis?.takeIf { it >= 0L }
            )
        }.sortedByDescending { it.relevance }.take(maxResults)
        val evidence = ResearchEvidencePolicy.assess(query, results, now)
        val response = WebResearchResponse(query, results, false,
            if (results.isEmpty()) "Aucun résultat exploitable et sûr n'a été retourné." else null,
            evidence)
        cache[key] = CacheEntry(now, response)
        while (cache.size > 64) cache.remove(cache.keys.first())
        return response
    }

    private fun relevance(query: String, title: String, snippet: String): Double {
        val terms = tokens(query)
        if (terms.isEmpty()) return 0.0
        val body = tokens(title + " " + snippet)
        val titleTerms = tokens(title)
        val overlap = terms.count { it in body }.toDouble() / terms.size
        val titleBoost = terms.count { it in titleTerms }.toDouble() / terms.size
        return (overlap * 0.70 + titleBoost * 0.30).coerceIn(0.0, 1.0)
    }

    private fun tokens(value: String): Set<String> =
        value.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }.toSet()

    private fun String.cleanBounded(limit: Int): String =
        replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), " ").replace(Regex("\\s+"), " ").trim().take(limit)

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

/**
 * Fallback policy: explicit web requests are handled directly; otherwise the
 * Web is consulted only when the local answer clearly signals missing knowledge
 * or the question explicitly asks for current information. Personal, destructive,
 * action, translation and document requests never trigger this fallback.
 */
object WebResearchRoutingPolicy {
    private val excluded = setOf(
        ConversationIntent.GREETING, ConversationIntent.IDENTITY, ConversationIntent.HELP,
        ConversationIntent.TIME, ConversationIntent.DATE, ConversationIntent.MEMORY_RECALL,
        ConversationIntent.MEMORY_WRITE, ConversationIntent.MEMORY_DELETE,
        ConversationIntent.DOCUMENT_QUERY, ConversationIntent.TRANSLATION, ConversationIntent.SUMMARIZATION,
        ConversationIntent.CODING, ConversationIntent.ACTION_REQUEST, ConversationIntent.STATUS
    )
    private val freshnessTerms = setOf(
        "actuel", "actuellement", "aujourd", "dernier", "derniere", "recent",
        "recemment", "prix", "meteo", "actualite", "actualites", "today", "current",
        "latest", "recent", "news", "price", "weather"
    )
    private val missingKnowledgeSignals = listOf(
        "je ne sais pas", "je n ai pas trouve", "aucune information fiable",
        "je ne dispose pas d information", "informations insuffisantes",
        "je manque d informations", "aucun modele ia conversationnel avance n est charge",
        "i do not know", "i don t know", "i couldn t find", "not enough information",
        "no reliable information", "i don t have information"
    )

    fun shouldFallback(analysis: ConversationAnalysis, localAnswer: String): Boolean {
        if (analysis.intent == ConversationIntent.WEB_RESEARCH || analysis.intent in excluded ||
            analysis.normalizedText.contains("de moi") || analysis.normalizedText.contains("sur moi") ||
            analysis.normalizedText.contains("about me") ||
            analysis.risk == ConversationRisk.SENSITIVE ||
            analysis.risk == ConversationRisk.EXTERNAL_SIDE_EFFECT ||
            analysis.risk == ConversationRisk.DESTRUCTIVE) return false
        val queryTerms = analysis.normalizedText.split(' ').toSet()
        if (queryTerms.any { it in freshnessTerms }) return true
        val answer = ConversationUnderstanding.normalize(localAnswer)
        return missingKnowledgeSignals.any(answer::contains)
    }
}

/** No knowledge is persisted unless the user selected the result or enabled auto-save. */
object KnowledgeAcquisitionPolicy {
    fun maySave(relevance: Double, explicitlySelected: Boolean, autoSaveEnabled: Boolean): Boolean =
        relevance in 0.25..1.0 && (explicitlySelected || autoSaveEnabled)
}
