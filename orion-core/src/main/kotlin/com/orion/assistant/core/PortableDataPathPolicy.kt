package com.orion.assistant.core

/**
 * Canonical path and quota policy for the future user-owned ORION data/ tree.
 *
 * This policy deliberately validates names only. It does not claim that data is
 * encrypted, authenticated, malware-free, or safe to merge; those are separate
 * bundle-format and import-transaction responsibilities.
 */
enum class PortableDataArea(
    val directory: String,
    val maxEntryBytes: Long
) {
    MEMORY("memory", 64L * 1024L * 1024L),
    KNOWLEDGE("knowledge", 256L * 1024L * 1024L),
    DOCUMENTS("documents", 2L * 1024L * 1024L * 1024L),
    CONVERSATIONS("conversations", 128L * 1024L * 1024L),
    SECURITY("security", 32L * 1024L * 1024L),
    TASKS("tasks", 64L * 1024L * 1024L),
    MODELS("models", 2L * 1024L * 1024L * 1024L),
    INDEXES("indexes", 512L * 1024L * 1024L),
    BACKUPS("backups", 2L * 1024L * 1024L * 1024L),
    SETTINGS("settings", 16L * 1024L * 1024L);

    companion object {
        fun fromDirectory(value: String): PortableDataArea? =
            entries.firstOrNull { it.directory == value }
    }
}

data class PortableDataPath(
    val normalizedPath: String,
    val area: PortableDataArea,
    val relativePath: String
)

object PortableDataPathPolicy {
    const val MAX_PATH_LENGTH = 240
    const val MAX_SEGMENTS = 11
    const val MAX_BUNDLE_BYTES = 4L * 1024L * 1024L * 1024L
    private val segmentPattern = Regex("[A-Za-z0-9][A-Za-z0-9._ -]{0,99}")
    private val securitySubdirectories = setOf("system", "audit", "policies")
    private val sensitiveSecurityName = Regex("(?i)(?:^|[._-])(auth|token|secret|keyring|credential|password|private-key)(?:[._-]|$)")
    private val sensitiveKeyExtensions = setOf("pem", "p12", "pfx", "jks", "keystore", "key")

    /**
     * Accepts only relative POSIX paths rooted in a known data/ area.
     * Rejects traversal, alternate separators, control characters, URI-like
     * paths, hidden staging names, and non-canonical repeated separators.
     */
    fun parse(path: String): PortableDataPath? {
        if (path.isEmpty() || path.length > MAX_PATH_LENGTH) return null
        if (path.startsWith('/') || path.startsWith('\\') ||
            path.contains('\\') || path.contains(':') ||
            path.any { it.code < 0x20 || it.code == 0x7f }) return null

        val parts = path.split('/')
        if (parts.size !in 2..MAX_SEGMENTS || parts.any { it.isEmpty() }) return null
        if (parts.any { it == "." || it == ".." || it.startsWith(".") }) return null
        if (parts.any { segment ->
            if (!segmentPattern.matches(segment) || segment.endsWith(' ') || segment.endsWith('.')) return null
            val deviceName = segment.substringBefore('.').uppercase(java.util.Locale.ROOT)
            deviceName in setOf("CON", "PRN", "AUX", "NUL") ||
                deviceName.matches(Regex("COM[1-9]")) || deviceName.matches(Regex("LPT[1-9]"))
        }) return null

        val area = PortableDataArea.fromDirectory(parts.first()) ?: return null
        if (area == PortableDataArea.SECURITY) {
            if (parts.size < 3 || parts[1] !in securitySubdirectories) return null
            if (parts.drop(2).any { segment ->
                sensitiveSecurityName.containsMatchIn(segment) ||
                    segment.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in sensitiveKeyExtensions
            }) return null
        }
        val relative = parts.drop(1).joinToString("/")
        return PortableDataPath(
            normalizedPath = "data/${area.directory}/$relative",
            area = area,
            relativePath = relative
        )
    }

    fun accepts(path: String, uncompressedBytes: Long): Boolean {
        if (uncompressedBytes < 0L) return false
        val parsed = parse(path) ?: return false
        return uncompressedBytes <= parsed.area.maxEntryBytes &&
            uncompressedBytes <= MAX_BUNDLE_BYTES
    }
}
