package com.orion.assistant

import com.orion.assistant.core.OrionKnowledgeItem
import com.orion.assistant.core.OrionSearchProvider
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Lightweight public-web fallback using the French Wikipedia search API.
 * This is one source adapter, not a general-purpose web search engine.
 */
class WikipediaSearchProvider : OrionSearchProvider {
    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
        if (query.isBlank() || limit <= 0) return emptyList()
        val safeLimit = limit.coerceAtMost(5)
        val encoded = URLEncoder.encode(query.take(240), "UTF-8")
        val url = URL("https://fr.wikipedia.org/w/rest.php/v1/search/page?q=$encoded&limit=$safeLimit")
        val connection = runCatching { url.openConnection() as HttpURLConnection }.getOrNull()
            ?: return emptyList()
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 3_000
            connection.readTimeout = 5_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "ORION-ULTIMATE/0.5 (Android assistant)")
            if (connection.responseCode !in 200..299) return emptyList()
            val payload = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val pages = payload.optJSONArray("pages") ?: return emptyList()
            buildList {
                for (index in 0 until pages.length()) {
                    val page = pages.optJSONObject(index) ?: continue
                    val title = page.optString("title").trim()
                    val excerpt = page.optString("excerpt").trim()
                    val description = page.optString("description").trim()
                    if (title.isBlank()) continue
                    val text = listOf(description, excerpt)
                        .filter { it.isNotBlank() }
                        .joinToString("\n")
                    if (text.isBlank()) continue
                    val key = page.optString("key").ifBlank { title }
                    val wikiPath = URLEncoder.encode(key, "UTF-8").replace("+", "_")
                    add(
                        OrionKnowledgeItem(
                            title = title,
                            content = text.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim(),
                            source = "https://fr.wikipedia.org/wiki/$wikiPath"
                        )
                    )
                    if (size >= safeLimit) break
                }
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection.disconnect()
        }
    }
}
