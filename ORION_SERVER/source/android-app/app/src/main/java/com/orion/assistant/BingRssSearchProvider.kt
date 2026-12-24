package com.orion.assistant

import com.orion.assistant.core.OrionKnowledgeItem
import com.orion.assistant.core.OrionSearchProvider
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Keyless Bing RSS web-search adapter. It is one source in the unified search
 * fan-out; failures are isolated by OrionUnifiedSearchEngine.
 */
class BingRssSearchProvider(
    private val connectTimeoutMillis: Int = 2_500,
    private val readTimeoutMillis: Int = 3_500,
    private val maxResponseBytes: Int = 1_000_000
) : OrionSearchProvider {
    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
        val normalized = query.trim().replace(Regex("\\s+"), " ")
        if (normalized.isEmpty() || limit <= 0) return emptyList()
        val encoded = URLEncoder.encode(normalized, Charsets.UTF_8.name())
        val connection = (URL("https://www.bing.com/search?format=rss&q=$encoded")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            setRequestProperty("Accept", "application/rss+xml, application/xml;q=0.9")
            setRequestProperty("User-Agent", "ORION-Assistant/1.0")
            instanceFollowRedirects = true
        }
        return try {
            val status = connection.responseCode
            if (status !in 200..299) return emptyList()
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxResponseBytes) return emptyList()
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val factory = DocumentBuilderFactory.newInstance().apply {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                // Use the standardized property names as strings: Android's
                // javax.xml.XMLConstants may not expose these constants at compile time.
                setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "")
                setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "")
                isXIncludeAware = false
                isExpandEntityReferences = false
            }
            val document = factory.newDocumentBuilder().parse(bytes.inputStream())
            val nodes = document.getElementsByTagName("item")
            (0 until nodes.length).mapNotNull { index ->
                val node = nodes.item(index)
                val title = node.childText("title")
                val description = node.childText("description")
                val link = node.childText("link")
                if (title.isBlank() || description.isBlank() ||
                    !link.startsWith("https://") && !link.startsWith("http://")
                ) null else OrionKnowledgeItem(
                    title = title.take(500),
                    content = description.take(8_000),
                    source = link.take(2_000)
                )
            }.distinctBy { it.source }.take(limit)
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection.disconnect()
        }
    }

    private fun org.w3c.dom.Node.childText(name: String): String {
        val nodes = (this as? org.w3c.dom.Element)?.getElementsByTagName(name)
            ?: return ""
        return nodes.item(0)?.textContent?.trim().orEmpty()
    }
}
