package com.orion.assistant.core

import java.io.File
import java.io.FileInputStream
import java.util.Properties

/**
 * Sidecar de métadonnées explicites pour un GGUF.
 *
 * Fichier associé : <nom-du-modele.gguf>.orion.properties
 * Les champs absents restent inconnus : aucun nom de fichier ne sert à deviner
 * la famille, la licence, les capacités ou la taille du modèle.
 */
object ModelManifestCodec {
    const val MAX_MANIFEST_BYTES = 16L * 1024L

    private val allowedKeys = setOf(
        "schemaVersion", "id", "displayName", "family", "parameterCountBillions",
        "quantization", "maxContextTokens", "recommendedMinRamBytes",
        "supportedPlatforms", "supportedArchitectures", "runtimeBackend",
        "tasks", "qualityRank", "licenseId", "sourceUri"
    )

    fun sidecarFor(modelFile: File): File =
        File(modelFile.parentFile ?: File("."), modelFile.name + ".orion.properties")

    /**
     * Enregistre une déclaration locale explicite de capacités.
     * Ce mécanisme ne certifie ni les performances, ni la licence, ni la provenance :
     * les champs correspondants restent volontairement inconnus.
     */
    fun writeLocalDeclaration(
        modelFile: File,
        displayName: String,
        maxContextTokens: Int,
        tasks: Set<ModelTask>,
        architecture: String
    ): ModelCatalogEntry? = runCatching {
        val model = modelFile.canonicalFile
        require(model.isFile && model.extension.equals("gguf", ignoreCase = true))
        require(displayName.isNotBlank() && displayName.length <= 180)
        require(maxContextTokens in 256..131072)
        require(tasks.isNotEmpty() && tasks.size <= ModelTask.entries.size)
        require(architecture.matches(Regex("[A-Za-z0-9._-]{2,40}")))
        val checksum = FileSha256.of(model)
        val target = sidecarFor(model).canonicalFile
        require(target.parentFile == model.parentFile)
        val backup = if (target.isFile) target.readBytes() else null
        val temporary = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
        try {
            val properties = Properties().apply {
                setProperty("schemaVersion", "1")
                setProperty("id", "local-${checksum.take(16)}")
                setProperty("displayName", displayName.trim())
                setProperty("family", "unknown")
                setProperty("parameterCountBillions", "0")
                setProperty("quantization", "unknown")
                setProperty("maxContextTokens", maxContextTokens.toString())
                setProperty("recommendedMinRamBytes", "0")
                setProperty("supportedPlatforms", "ANDROID")
                setProperty("supportedArchitectures", architecture)
                setProperty("runtimeBackend", "llama.cpp")
                setProperty("tasks", tasks.map { it.name }.sorted().joinToString(","))
                setProperty("qualityRank", "0")
                setProperty("licenseId", "unknown")
                setProperty("sourceUri", "local://orion-import")
            }
            java.io.FileOutputStream(temporary, false).use { output ->
                properties.store(output, "ORION user-declared capabilities; not independently verified")
                output.fd.sync()
            }
            require(temporary.length() in 1L..MAX_MANIFEST_BYTES)
            try {
                java.nio.file.Files.move(
                    temporary.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    temporary.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
            val decoded = decode(model)
            require(decoded != null && decoded.sha256 == checksum)
            decoded
        } catch (error: Throwable) {
            if (backup != null) target.writeBytes(backup) else target.delete()
            throw error
        } finally {
            temporary.delete()
        }
    }.getOrNull()

    fun decode(modelFile: File): ModelCatalogEntry? = runCatching {
        val model = modelFile.canonicalFile
        require(model.isFile && model.extension.equals("gguf", ignoreCase = true))
        decodeWithVerifiedChecksum(model, FileSha256.of(model))
    }.getOrNull()

    internal fun decodeWithVerifiedChecksum(modelFile: File, verifiedSha256: String): ModelCatalogEntry? = runCatching {
        val model = modelFile.canonicalFile
        require(model.isFile && model.extension.equals("gguf", ignoreCase = true))
        require(verifiedSha256.matches(Regex("[a-fA-F0-9]{64}")))
        FileInputStream(model).use { input ->
            val header = ByteArray(8)
            require(input.read(header) == 8 && String(header, 0, 4, Charsets.US_ASCII) == "GGUF")
            val version = (header[4].toInt() and 0xff) or
                ((header[5].toInt() and 0xff) shl 8) or
                ((header[6].toInt() and 0xff) shl 16) or
                ((header[7].toInt() and 0xff) shl 24)
            require(version in 2..3)
        }
        val sha256 = verifiedSha256
        val sidecar = sidecarFor(model).canonicalFile
        require(sidecar.parentFile == model.parentFile && sidecar.isFile)
        require(sidecar.length() in 1L..MAX_MANIFEST_BYTES)

        val properties = Properties()
        FileInputStream(sidecar).use { properties.load(it) }
        val keys = properties.stringPropertyNames()
        require(keys.containsAll(allowedKeys) && keys.all { it in allowedKeys })
        require(properties.getProperty("schemaVersion") == "1")

        fun required(key: String): String =
            properties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
                ?: error("Champ de manifeste manquant : $key")

        fun csv(key: String): Set<String> = required(key).split(',')
            .map { it.trim() }.filter { it.isNotEmpty() }.toSet().also {
                require(it.isNotEmpty() && it.size == required(key).split(',').size)
            }

        val tasks = csv("tasks").map { ModelTask.valueOf(it.uppercase()) }.toSet()
        val entry = ModelCatalogEntry(
            id = required("id"),
            displayName = required("displayName"),
            family = required("family"),
            parameterCountBillions = required("parameterCountBillions").toDouble(),
            quantization = required("quantization"),
            fileName = model.name,
            fileBytes = model.length(),
            maxContextTokens = required("maxContextTokens").toInt(),
            recommendedMinRamBytes = required("recommendedMinRamBytes").toLong(),
            supportedPlatforms = csv("supportedPlatforms"),
            supportedArchitectures = csv("supportedArchitectures"),
            runtimeBackend = required("runtimeBackend"),
            tasks = tasks,
            qualityRank = required("qualityRank").toInt(),
            licenseId = required("licenseId"),
            sourceUri = required("sourceUri"),
            installed = true,
            integrity = ModelIntegrity.CHECKSUM_VERIFIED,
            sha256 = sha256.lowercase()
        )
        entry
    }.getOrNull()
}
