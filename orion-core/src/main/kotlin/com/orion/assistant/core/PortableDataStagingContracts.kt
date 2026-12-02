package com.orion.assistant.core

import java.io.InputStream

/** Portable staging contract shared by archive importers and filesystem adapters. */
interface PortableDataStagingStore {
    fun begin(bundleId: String): PortableDataStagingSession
}

interface PortableDataStagingSession {
    fun stage(path: String, input: InputStream, maxBytes: Long): PortableDataPayload
    fun commit(conflictPolicy: PortableDataConflictPolicy): Int
    fun rollback()
}

class PortableDataPayload(private val opener: () -> InputStream) {
    fun openStream(): InputStream = opener()
}

enum class PortableDataConflictPolicy {
    REJECT_EXISTING,
    KEEP_EXISTING,
    REPLACE_EXISTING
}

enum class PortableDataArea(val maxEntryBytes: Long) {
    MEMORY(8L * 1024 * 1024),
    KNOWLEDGE(16L * 1024 * 1024),
    CONVERSATIONS(16L * 1024 * 1024),
    DOCUMENTS(32L * 1024 * 1024),
    DICTIONARIES(16L * 1024 * 1024),
    MODELS(4L * 1024 * 1024 * 1024),
    RESEARCH(16L * 1024 * 1024)
}

data class PortableDataPath(
    val area: PortableDataArea,
    val relativePath: String,
    val normalizedPath: String
)

/**
 * Accept only canonical relative paths inside known DATA categories.
 * Absolute paths, traversal, control characters, alternate separators and
 * ambiguous dot segments are rejected before filesystem resolution.
 */
object PortableDataPathPolicy {
    private val allowedRoots = mapOf(
        "memory" to PortableDataArea.MEMORY,
        "knowledge" to PortableDataArea.KNOWLEDGE,
        "conversations" to PortableDataArea.CONVERSATIONS,
        "documents" to PortableDataArea.DOCUMENTS,
        "dictionaries" to PortableDataArea.DICTIONARIES,
        "models" to PortableDataArea.MODELS,
        "research" to PortableDataArea.RESEARCH
    )

    fun parse(path: String): PortableDataPath? {
        if (path.isBlank() || path.length > 512 || path.startsWith("/") ||
            path.startsWith("\\\\") || '\\' in path || ':' in path ||
            path.any { it.code < 0x20 || it.code == 0x7f }
        ) return null

        val segments = path.split('/')
        if (segments.size < 2 || segments.any { it.isBlank() || it == "." || it == ".." }) return null
        if (segments.any { it.length > 128 || it.endsWith(".") || it.endsWith(" ") }) return null
        val area = allowedRoots[segments.first()] ?: return null
        val normalized = segments.joinToString("/")
        return PortableDataPath(area, normalized, "data/$normalized")
    }
}
