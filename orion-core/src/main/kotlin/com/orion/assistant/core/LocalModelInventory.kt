package com.orion.assistant.core

import java.io.File

/**
 * Inventaire local en lecture seule des GGUF d'un répertoire ORION.
 *
 * Chaque fichier est vérifié individuellement (chemin canonique, taille, magic/version,
 * SHA-256) avant d'être exposé au catalogue. Les fichiers invalides sont ignorés.
 * Aucun fichier n'est déplacé, supprimé, téléchargé ou chargé.
 */
object LocalModelInventory {
    const val DEFAULT_MAX_MODELS = 32
    const val DEFAULT_MAX_FILE_BYTES = 2L * 1024L * 1024L * 1024L

    data class ScanResult(
        val entries: List<ModelCatalogEntry>,
        val rejectedFiles: List<String>,
        val truncated: Boolean
    )

    fun scan(
        directory: File,
        architecture: String,
        maxModels: Int = DEFAULT_MAX_MODELS,
        maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_FILE_BYTES
    ): ScanResult {
        require(maxModels in 1..256) { "Limite d'inventaire hors bornes." }
        require(maxFileBytes >= 8L && maxTotalBytes >= 8L) { "Taille maximale invalide." }
        require(architecture.isNotBlank()) { "Architecture obligatoire." }

        val root = runCatching { directory.canonicalFile }.getOrNull()
            ?: return ScanResult(emptyList(), emptyList(), false)
        if (!root.isDirectory) return ScanResult(emptyList(), emptyList(), false)

        val files = root.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            ?: return ScanResult(emptyList(), emptyList(), false)

        var truncated = files.size > maxModels
        val entries = mutableListOf<ModelCatalogEntry>()
        val rejected = mutableListOf<String>()
        var bytesHashed = 0L

        files.take(maxModels).forEach { candidate ->
            val canonical = runCatching { candidate.canonicalFile }.getOrNull()
            if (canonical == null || canonical.parentFile != root ||
                !canonical.isFile || canonical.length() !in 8L..maxFileBytes) {
                rejected += candidate.name
                return@forEach
            }

            if (canonical.length() > maxTotalBytes - bytesHashed) {
                rejected += candidate.name
                truncated = true
                return@forEach
            }
            bytesHashed += canonical.length()
            val checksum = runCatching { FileSha256.of(canonical) }.getOrNull()
            val sidecar = ModelManifestCodec.sidecarFor(canonical)
            val entry = checksum?.let { verified ->
                if (sidecar.exists()) {
                    // Un manifeste présent mais invalide entraîne un rejet : ne pas masquer
                    // une déclaration incorrecte en reclassant le modèle comme générique.
                    ModelManifestCodec.decodeWithVerifiedChecksum(canonical, verified)
                } else {
                    LocalModelCatalogFactory.importedGguf(canonical, verified, architecture)
                }
            }
            if (entry == null) rejected += candidate.name else entries += entry
        }

        return ScanResult(
            entries = entries.distinctBy { it.id }.sortedBy { it.displayName.lowercase() },
            rejectedFiles = rejected.distinct().sorted(),
            truncated = truncated
        )
    }
}
