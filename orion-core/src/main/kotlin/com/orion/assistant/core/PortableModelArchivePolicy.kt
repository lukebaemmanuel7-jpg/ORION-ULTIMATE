package com.orion.assistant.core

enum class PortableArchiveEntryKind { MODEL, MANIFEST }

data class PortableArchiveEntry(
    val name: String,
    val modelFileName: String,
    val kind: PortableArchiveEntryKind
)

/**
 * Allowlist for portable model archive entries.
 * Only canonical lowercase SHA-256 filenames are accepted; paths and arbitrary
 * metadata files are never extracted.
 */
object PortableModelArchivePolicy {
    private val modelPattern = Regex("[a-f0-9]{64}\\.gguf")
    private val manifestPattern = Regex("[a-f0-9]{64}\\.gguf\\.orion\\.properties")

    fun parse(name: String): PortableArchiveEntry? {
        if (name.isBlank() || name.length > 96 || name.contains('/') || name.contains('\\\\')) return null
        return when {
            modelPattern.matches(name) -> PortableArchiveEntry(
                name, name, PortableArchiveEntryKind.MODEL
            )
            manifestPattern.matches(name) -> {
                val modelName = name.removeSuffix(".orion.properties")
                PortableArchiveEntry(name, modelName, PortableArchiveEntryKind.MANIFEST)
            }
            else -> null
        }
    }
}
