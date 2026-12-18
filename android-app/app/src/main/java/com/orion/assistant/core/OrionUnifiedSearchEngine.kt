package com.orion.assistant.core

import java.net.URI
import java.util.LinkedHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Callable
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Single retrieval coordinator for all registered search providers.
 * It tolerates partial provider failures, applies one shared deadline,
 * deduplicates sources, ranks hits and keeps a small TTL cache.
 */
class OrionUnifiedSearchEngine(
    private val providers: List<OrionSearchProvider>,
    private val maxResults: Int = 5,
    private val timeoutMillis: Long = 4_500,
    private val cacheTtlMillis: Long = 300_000,
    private val maxCacheEntries: Int = 256
) : OrionSearchProvider, AutoCloseable {

    private data class CacheEntry(val storedAt: Long, val results: List<OrionKnowledgeItem>)

    // Provider work is deliberately serialized and queue-bounded. Search fan-out
    // must not create parallel network workloads or an unbounded executor backlog.
    private val executor = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(32),
        { task -> Thread(task, "orion-unified-search").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )
    private val cache = LinkedHashMap<String, CacheEntry>(16, 0.75f, true)

    init {
        require(maxResults > 0)
        require(timeoutMillis > 0)
        require(cacheTtlMillis >= 0)
        require(maxCacheEntries > 0)
    }

    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
        val normalized = query.trim().replace(Regex("\\s+"), " ")
        if (normalized.isEmpty() || normalized.length > 2_048 || limit <= 0 || providers.isEmpty()) return emptyList()
        val boundedLimit = limit.coerceAtMost(maxResults)
        val key = normalized.lowercase()
        cached(key)?.let { return it.take(boundedLimit) }

        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        val futures = providers.mapNotNull { provider ->
            try {
                executor.submit(Callable {
                    runCatching { provider.search(normalized, boundedLimit) }
                        .getOrDefault(emptyList())
                })
            } catch (_: RejectedExecutionException) {
                null
            }
        }

        val collected = mutableListOf<OrionKnowledgeItem>()
        futures.forEach { future ->
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) {
                future.cancel(true)
            } else {
                runCatching {
                    collected.addAll(future.get(remaining, TimeUnit.NANOSECONDS))
                }.onFailure {
                    future.cancel(true)
                }
            }
        }

        val ranked = rankAndDeduplicate(normalized, collected, boundedLimit)
        store(key, ranked)
        return ranked
    }

    private fun rankAndDeduplicate(
        query: String,
        items: List<OrionKnowledgeItem>,
        limit: Int
    ): List<OrionKnowledgeItem> {
        val terms = tokens(query)
        val seen = mutableSetOf<String>()
        return items.mapNotNull { item ->
            if (item.title.isBlank() || item.content.isBlank()) return@mapNotNull null
            // Web hits require a valid HTTP(S) source before returning or persisting.
            val sourceKey = normalizedWebSource(item.source) ?: return@mapNotNull null
            if (!seen.add(sourceKey)) return@mapNotNull null
            val titleTerms = tokens(item.title)
            val bodyTerms = tokens(item.content)
            val score = terms.sumOf { term ->
                (if (term in titleTerms) 4 else 0) + (if (term in bodyTerms) 1 else 0)
            }
            score to item
        }.sortedWith(
            compareByDescending<Pair<Int, OrionKnowledgeItem>> { it.first }
                .thenBy { it.second.title.lowercase() }
        ).take(limit).map { it.second }
    }

    private fun normalizedWebSource(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            val uri = URI(value).normalize()
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase()
            require((scheme == "http" || scheme == "https") && !host.isNullOrBlank())
            require(uri.rawUserInfo == null)
            val port = when {
                scheme == "http" && uri.port == 80 -> -1
                scheme == "https" && uri.port == 443 -> -1
                else -> uri.port
            }
            URI(scheme, uri.userInfo, host, port, uri.path?.takeIf { it.isNotEmpty() }, uri.query, null).toASCIIString()
        }.getOrNull()
    }

    private fun cached(key: String): List<OrionKnowledgeItem>? = synchronized(cache) {
        val entry = cache[key] ?: return@synchronized null
        if (System.currentTimeMillis() - entry.storedAt > cacheTtlMillis) {
            cache.remove(key)
            null
        } else entry.results
    }

    private fun store(key: String, results: List<OrionKnowledgeItem>) = synchronized(cache) {
        cache[key] = CacheEntry(System.currentTimeMillis(), results.toList())
        while (cache.size > maxCacheEntries) {
            val eldest = cache.entries.iterator()
            if (!eldest.hasNext()) break
            eldest.next()
            eldest.remove()
        }
    }

    private fun tokens(value: String): Set<String> =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }.toSet()

    override fun close() {
        executor.shutdownNow()
        synchronized(cache) { cache.clear() }
    }
}
