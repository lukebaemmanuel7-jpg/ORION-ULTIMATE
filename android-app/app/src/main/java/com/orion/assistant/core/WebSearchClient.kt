package com.orion.assistant.core

import org.jsoup.Jsoup
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** Recherche web déclenchée explicitement par l'utilisateur. Les requêtes quittent l'appareil. */
class WebSearchClient {
    data class Result(val title: String, val url: String, val snippet: String)

    fun search(query: String, limit: Int = 6): List<Result> {
        val clean = query.trim().take(240)
        require(clean.length >= 2) { "La recherche doit contenir au moins deux caractères." }
        val document = Jsoup.connect("https://html.duckduckgo.com/html/")
            .data("q", clean)
            .userAgent("ORION-Android/0.6.0 (web search)")
            .timeout(12_000)
            .maxBodySize(2 * 1024 * 1024)
            .get()
        return document.select(".result").mapNotNull { item ->
            val anchor = item.selectFirst("a.result__a") ?: return@mapNotNull null
            val title = anchor.text().trim().take(180)
            val rawUrl = anchor.attr("href").trim()
            val url = normalizeResultUrl(rawUrl) ?: return@mapNotNull null
            val snippet = item.selectFirst(".result__snippet")?.text()?.trim().orEmpty().take(360)
            if (title.isBlank()) null else Result(title, url, snippet)
        }.distinctBy { it.url }.take(limit.coerceIn(1, 10))
    }

    private fun normalizeResultUrl(raw: String): String? {
        val decoded = if (raw.startsWith("/l/?") || raw.startsWith("https://duckduckgo.com/l/?")) {
            val query = raw.substringAfter('?', "")
            query.split('&').firstOrNull { it.startsWith("uddg=") }
                ?.substringAfter('=')?.let {
                    runCatching { URLDecoder.decode(it, StandardCharsets.UTF_8.name()) }.getOrNull()
                }
        } else raw
        val uri = runCatching { java.net.URI(decoded ?: return null) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        return uri.toASCIIString().take(1200)
    }
}
