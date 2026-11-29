package com.orion.assistant.core

import java.io.File

/**
 * Décrit un GGUF importé manuellement sans inventer sa famille, sa quantification,
 * sa licence ou ses capacités spécialisées. Seul le chat général est autorisé
 * tant qu'un manifeste vérifié n'apporte pas davantage de métadonnées.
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

        return ModelCatalogEntry(
            id = "local-${sha256.lowercase().take(16)}",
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
            sha256 = sha256.lowercase()
        )
    }
}
