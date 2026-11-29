package com.orion.assistant.core

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Recherche web explicite avec plusieurs formats de résultats de secours.
 * Aucune requête n'est lancée en arrière-plan.
 */
class WebSearchClient {
    data class Result(
        val title: String,
        val url: String,
        val snippet: String,
        val relevance: Double = 0.0,
        val providerId: String = "web-search",
        val fingerprint: String = "",
        val collectedAtEpochMillis: Long = 0L,
        val publishedAtEpochMillis: Long? = null,
        val evidenceLevel: String? = null,
        val evidenceFreshness: String? = null,
        val evidenceWarnings: List<String> = emptyList()
    )

    private val researchService by lazy {
        WebResearchService(WebSearchProvider { query, limit ->
            searchRaw(query, limit).map { result ->
                WebSearchHit(result.url, result.title, result.snippet, result.providerId, result.publishedAtEpochMillis)
            }
        })
    }

    fun search(query: String, limit: Int = 6): List<Result> {
        val response = researchService.search(query)
        if (response.results.isEmpty() && response.warning != null) {
            throw IllegalStateException(response.warning)
        }
        return response.results.take(limit.coerceIn(1, 10)).map { result ->
            Result(
                title = result.title,
                url = result.canonicalUrl,
                snippet = result.snippet,
                relevance = result.relevance,
                providerId = result.providerId,
                fingerprint = result.contentFingerprint,
                collectedAtEpochMillis = result.collectedAtEpochMillis,
                publishedAtEpochMillis = result.publishedAtEpochMillis,
                evidenceLevel = response.evidence?.level?.name,
                evidenceFreshness = response.evidence?.freshness?.name,
                evidenceWarnings = response.evidence?.warnings.orEmpty()
            )
        }
    }

    private fun searchRaw(query: String, limit: Int): List<Result> {
        val clean = query.trim().take(240)
        require(clean.length >= 2) { "La recherche doit contenir au moins deux caractères." }
        val max = limit.coerceIn(1, 10)
        val failures = mutableListOf<String>()

        // DuckDuckGo HTML : sélecteurs principaux et alternatifs pour tolérer les changements de page.
        runCatching { searchDuckDuckGoHtml(clean, max) }
            .onFailure { failures += "DuckDuckGo HTML: ${it.message ?: "indisponible"}" }
            .getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

        // DuckDuckGo Lite : page de secours, plus simple à analyser sur mobile.
        runCatching { searchDuckDuckGoLite(clean, max) }
            .onFailure { failures += "DuckDuckGo Lite: ${it.message ?: "indisponible"}" }
            .getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

        // Flux RSS Bing : troisième source si les deux pages HTML sont bloquées ou modifiées.
        runCatching { searchBingRss(clean, max) }
            .onFailure { failures += "Bing RSS: ${it.message ?: "indisponible"}" }
            .getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

        if (failures.size == 3) {
            throw IllegalStateException("Les moteurs de recherche ne répondent pas. Vérifie Internet puis réessaie. " +
                failures.joinToString(" | "))
        }
        return emptyList()
    }

    private fun searchDuckDuckGoHtml(query: String, limit: Int): List<Result> {
        val doc = Jsoup.connect("https://html.duckduckgo.com/html/").followRedirects(false)
            .data("q", query)
            .userAgent(USER_AGENT)
            .header("Accept-Language", "fr-FR,fr;q=0.9,en;q=0.7")
            .timeout(TIMEOUT_MS)
            .maxBodySize(MAX_BODY_BYTES)
            .get()
        return parseHtmlResults(doc, limit, "duckduckgo-html")
    }

    private fun searchDuckDuckGoLite(query: String, limit: Int): List<Result> {
        val doc = Jsoup.connect("https://lite.duckduckgo.com/lite/").followRedirects(false)
            .data("q", query)
            .userAgent(USER_AGENT)
            .header("Accept-Language", "fr-FR,fr;q=0.9,en;q=0.7")
            .timeout(TIMEOUT_MS)
            .maxBodySize(MAX_BODY_BYTES)
            .get()
        return parseHtmlResults(doc, limit, "duckduckgo-lite")
    }

    private fun parseHtmlResults(document: org.jsoup.nodes.Document, limit: Int, providerId: String): List<Result> {
        val candidates = document.select(
            "a.result__a, a.result-link, .result__title a, .web-result a[href], a[href*='uddg=']"
        )
        val parsed = candidates.mapNotNull { anchor ->
            val title = anchor.text().trim().take(180)
            val url = normalizeResultUrl(anchor.absUrl("href").ifBlank { anchor.attr("href") }) ?: return@mapNotNull null
            val container = anchor.closest(".result, .web-result, tr") ?: anchor.parent()
            val snippet = container?.selectFirst(".result__snippet, .result-snippet, .snippet, td")?.text()
                ?.trim()?.take(360).orEmpty()
            if (title.length < 2) null else Result(title, url, snippet, providerId = providerId)
        }
        return parsed.distinctBy { it.url }.take(limit)
    }

    private fun searchBingRss(query: String, limit: Int): List<Result> {
        val body = Jsoup.connect("https://www.bing.com/search").followRedirects(false)
            .data("format", "rss")
            .data("q", query)
            .userAgent(USER_AGENT)
            .header("Accept", "application/rss+xml, application/xml, text/xml")
            .timeout(TIMEOUT_MS)
            .maxBodySize(MAX_BODY_BYTES)
            .ignoreContentType(true)
            .execute()
            .body()
        val xml = Jsoup.parse(body, "", Parser.xmlParser())
        return xml.select("item").mapNotNull { item ->
            val title = item.selectFirst("title")?.text()?.trim()?.take(180).orEmpty()
            val url = normalizeResultUrl(item.selectFirst("link")?.text()?.trim().orEmpty()) ?: return@mapNotNull null
            val snippet = item.selectFirst("description")?.text()?.trim()?.take(360).orEmpty()
            if (title.length < 2) null else Result(title, url, snippet, providerId = "bing-rss")
        }.distinctBy { it.url }.take(limit)
    }

    private fun normalizeResultUrl(rawValue: String): String? {
        if (rawValue.isBlank()) return null
        var raw = rawValue.trim()
        if (raw.startsWith("//")) raw = "https:$raw"
        if (raw.startsWith("/l/?")) raw = "https://duckduckgo.com$raw"
        if (raw.contains("duckduckgo.com/l/?") || raw.contains("uddg=")) {
            val target = raw.substringAfter('?', "")
                .split('&')
                .firstOrNull { it.startsWith("uddg=") }
                ?.substringAfter('=')
            if (!target.isNullOrBlank()) {
                raw = runCatching { URLDecoder.decode(target, StandardCharsets.UTF_8.name()) }.getOrDefault(raw)
            }
        }
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            uri.host.isNullOrBlank() || uri.userInfo != null) return null
        val host = uri.host.lowercase()
        if (host == "duckduckgo.com" || host.endsWith(".duckduckgo.com") ||
            host == "bing.com" || host.endsWith(".bing.com")) return null
        return ResearchSourceUrlPolicy.canonicalize(raw)?.take(1200)
    }

    private companion object {
        const val TIMEOUT_MS = 8_000
        const val MAX_BODY_BYTES = 3 * 1024 * 1024
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36"
    }
}
