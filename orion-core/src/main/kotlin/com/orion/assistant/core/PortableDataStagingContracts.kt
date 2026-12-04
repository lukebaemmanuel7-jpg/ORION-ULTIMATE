package com.orion.assistant.core

import java.io.InputStream

/**
 * Portable DATA staging contracts shared by platform adapters.
 *
 * The JVM adapter implements crash-recoverable publication; Android SAF must
 * provide its own adapter and must not assume filesystem atomic-move semantics.
 */
enum class PortableDataConflictPolicy {
    REJECT_EXISTING,
    KEEP_EXISTING,
    REPLACE_EXISTING
}

enum class PortableDataArea(
    val directory: String,
    val maxEntryBytes: Long
) {
    MEMORY("memory", 8L * 1024 * 1024),
    KNOWLEDGE("knowledge", 16L * 1024 * 1024),
    CONVERSATIONS("conversations", 16L * 1024 * 1024),
    DOCUMENTS("documents", 64L * 1024 * 1024),
    INDEXES("indexes", 32L * 1024 * 1024),
    PROFILES("profiles", 2L * 1024 * 1024),
    SETTINGS("settings", 1L * 1024 * 1024)
}

data class PortableDataPath(
    val area: PortableDataArea,
    val normalizedPath: String,
    val relativePath: String
)

/**
 * Accepts only canonical relative paths under explicitly supported DATA areas.
 * Traversal, absolute paths, hidden components, separators and unknown areas
 * are rejected before any filesystem operation.
 */
object PortableDataPathPolicy {
    fun parse(path: String): PortableDataPath? {
        if (path.isBlank() || path.length > 1_024 || path.startsWith('/') ||
            path.contains('\\') || path.any { it == '\u0000' }
        ) return null

        val parts = path.split('/')
        if (parts.size !in 2..8 || parts.any { part ->
                part.isBlank() || part == "." || part == ".." ||
                    part.startsWith('.') ||
                    !part.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}"))
            }
        ) return null

        val area = PortableDataArea.entries.firstOrNull { it.directory == parts.first() }
            ?: return null
        val canonical = parts.joinToString("/")
        return PortableDataPath(area, canonical, canonical)
    }
}

/** A bounded staged payload; callers own and close each opened stream. */
fun interface PortableDataPayload {
    fun openStream(): InputStream
}

interface PortableDataStagingSession {
    fun stage(path: String, input: InputStream, maxBytes: Long): PortableDataPayload
    fun commit(conflictPolicy: PortableDataConflictPolicy): Int
    fun rollback()
}

fun interface PortableDataStagingStore {
    fun begin(bundleId: String): PortableDataStagingSession
}
