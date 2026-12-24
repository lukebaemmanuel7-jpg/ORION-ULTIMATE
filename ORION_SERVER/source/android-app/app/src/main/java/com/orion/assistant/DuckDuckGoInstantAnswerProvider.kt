package com.orion.assistant

import com.orion.assistant.core.OrionKnowledgeItem
import com.orion.assistant.core.OrionSearchProvider
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * DuckDuckGo Instant Answer adapter. This endpoint supplies abstracts and
 * related topics, not a full ranked web index; callers must label that scope.
 */
class DuckDuckGoInstantAnswerProvider : OrionSearchProvider {
    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
        if (query.isBlank() || limit <= 0) return emptyList()
        val encoded = URLEncoder.encode(query.trim().take(240), "UTF-8")
        val connection = runCatching {
            URL("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1")
                .openConnection() as HttpURLConnection
        }.getOrNull() ?: return emptyList()
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 2_500
            connection.readTimeout = 4_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "ORION-ULTIMATE/0.5")
            if (connection.responseCode !in 200..299) return emptyList()
            val json = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val output = mutableListOf<OrionKnowledgeItem>()
            fun add(title: String, text: String, source: String?) {
                if (output.size >= limit || title.isBlank() || text.isBlank()) return
                output += OrionKnowledgeItem(title.trim(), text.trim(), source?.takeIf { it.startsWith("https://") })
            }
            add(
                json.optString("Heading"),
                json.optString("AbstractText"),
                json.optString("AbstractURL")
            )
            fun collect(topics: JSONArray?) {
                if (topics == null || output.size >= limit) return
                for (i in 0 until topics.length()) {
                    if (output.size >= limit) break
                    val item = topics.optJSONObject(i) ?: continue
                    val nested = item.optJSONArray("Topics")
                    if (nested != null) {
                        collect(nested)
                    } else {
                        val text = item.optString("Text")
                        val first = text.indexOf(" - ")
                        val title = if (first > 0) text.substring(0, first) else text.take(100)
                        add(title, text, item.optString("FirstURL"))
                    }
                }
            }
            collect(json.optJSONArray("RelatedTopics"))
            output.distinctBy { it.source ?: it.title.lowercase() }.take(limit)
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection.disconnect()
        }
    }
}
