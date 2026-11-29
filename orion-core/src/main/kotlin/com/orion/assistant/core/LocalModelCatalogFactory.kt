package com.orion.assistant.core

import java.io.File
import java.io.FileInputStream

/**
 * Décrit un GGUF importé manuellement sans inventer sa famille, sa quantification,
 * sa licence ou ses capacités spécialisées. Le checksum fourni doit correspondre
 * réellement au contenu et l'en-tête GGUF doit être valide avant catalogage.
 */
object LocalModelCatalogFactory {
    fun importedGguf(
        file: File,
        sha256: String?,
        architecture: String
    ): ModelCatalogEntry? {
        val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return null
        if (!canonical.isFile || canonical.length() < 8L || !canonical.name.endsWith(".gguf", true)) return null
        if (sha256 == null || !sha256.matches(Regex("[a-fA-F0-9]{64}"))) return null
        if (architecture.isBlank()) return null

        val headerValid = runCatching {
            FileInputStream(canonical).use { input ->
                val header = ByteArray(8)
                if (input.read(header) != 8 || String(header, 0, 4, Charsets.US_ASCII) != "GGUF") {
                    return@use false
                }
                val version = (header[4].toInt() and 0xff) or
                    ((header[5].toInt() and 0xff) shl 8) or
                    ((header[6].toInt() and 0xff) shl 16) or
                    ((header[7].toInt() and 0xff) shl 24)
                version in 2..3
            }
        }.getOrDefault(false)
        if (!headerValid) return null

        val actualSha256 = runCatching { FileSha256.of(canonical) }.getOrNull() ?: return null
        if (!actualSha256.equals(sha256, ignoreCase = true)) return null

        return ModelCatalogEntry(
            id = "local-${actualSha256.lowercase().take(16)}",
            displayName = canonical.name,
            family = "unknown",
            parameterCountBillions = 0.0,
            quantization = "unknown",
            fileName = canonical.name,
            fileBytes = canonical.length(),
            maxContextTokens = 640,
            recommendedMinRamBytes = 0L,
            supportedPlatforms = setOf("ANDROID"),
            supportedArchitectures = setOf(architecture),
            runtimeBackend = "llama.cpp",
            tasks = setOf(ModelTask.GENERAL_CHAT),
            qualityRank = 0,
            licenseId = "unknown",
            sourceUri = "local://orion-import",
            installed = true,
            integrity = ModelIntegrity.CHECKSUM_VERIFIED,
            sha256 = actualSha256
        )
    }
}
