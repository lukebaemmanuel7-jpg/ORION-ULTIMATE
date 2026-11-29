package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import java.util.Locale

/**
 * Bibliothèque persistante de modèles distincte du slot actif historique.
 * Les imports sont immuables et adressés par SHA-256 : importer un second modèle
 * ne remplace jamais le premier ni le modèle actuellement chargé.
 */
class LocalModelLibrary(private val context: Context) {
    companion object {
        const val MAX_MODEL_BYTES = 2L * 1024L * 1024L * 1024L
        const val MIN_FREE_BYTES = 512L * 1024L * 1024L
        const val MAX_MODELS = 32
        const val MAX_LIBRARY_BYTES = 8L * 1024L * 1024L * 1024L
    }

    private val root = File(context.filesDir, "models/library").apply { mkdirs() }
    @Volatile private var cachedScan: LocalModelInventory.ScanResult? = null

    data class ImportResult(
        val file: File,
        val sha256: String,
        val bytes: Long,
        val alreadyPresent: Boolean
    )

    private fun displayName(uri: Uri): String {
        val fromProvider = context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        return (fromProvider ?: uri.lastPathSegment ?: "model.gguf")
            .substringAfterLast('/').take(180)
    }


    private fun ensureDefaultManifest(model: File, checksum: String, originalName: String) {
        val sidecar = ModelManifestCodec.sidecarFor(model)
        if (sidecar.exists()) return
        val temporary = File(root, ".${model.name}.manifest.tmp")
        val properties = Properties().apply {
            setProperty("schemaVersion", "1")
            setProperty("id", "local-${checksum.take(16)}")
            setProperty("displayName", originalName.take(180))
            setProperty("family", "unknown")
            setProperty("parameterCountBillions", "0")
            setProperty("quantization", "unknown")
            setProperty("maxContextTokens", "640")
            setProperty("recommendedMinRamBytes", "0")
            setProperty("supportedPlatforms", "ANDROID")
            setProperty("supportedArchitectures", android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
            setProperty("runtimeBackend", "llama.cpp")
            setProperty("tasks", "GENERAL_CHAT")
            setProperty("qualityRank", "0")
            setProperty("licenseId", "unknown")
            setProperty("sourceUri", "local://orion-import")
        }
        try {
            FileOutputStream(temporary, false).use { output ->
                properties.store(output, "ORION local model metadata; unknown fields are intentionally not inferred")
                output.fd.sync()
            }
            try {
                java.nio.file.Files.move(
                    temporary.toPath(), sidecar.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                if (!temporary.renameTo(sidecar)) throw IllegalStateException("Impossible d'enregistrer le manifeste local.")
            }
        } finally {
            temporary.delete()
        }
    }

    @Synchronized
    fun import(uri: Uri): ImportResult {
        val name = displayName(uri)
        require(name.endsWith(".gguf", ignoreCase = true)) { "Sélectionne un fichier GGUF." }
        val staging = File(root, ".import-${System.nanoTime()}.part")
        try {
            val announcedSize = context.contentResolver.query(
                uri, arrayOf(OpenableColumns.SIZE), null, null, null
            )?.use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null }
            require(announcedSize == null || announcedSize in 8L..MAX_MODEL_BYTES) {
                "Modèle trop volumineux : limite de 2 Gio."
            }
            require(root.usableSpace > (announcedSize ?: 0L) + MIN_FREE_BYTES) {
                "Espace insuffisant : ORION préserve 512 Mio de réserve."
            }

            var copied = 0L
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Impossible de lire le document sélectionné." }
                FileOutputStream(staging, false).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= MAX_MODEL_BYTES) { "La limite de 2 Gio est dépassée." }
                        require(root.usableSpace - count.toLong() >= MIN_FREE_BYTES) {
                            "Import interrompu pour préserver 512 Mio libres."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            require(copied >= 8L && (announcedSize == null || copied == announcedSize)) {
                "Import incomplet ou taille incohérente."
            }
            val checksum = FileSha256.of(staging)
            val headerValid = staging.inputStream().use { input ->
                val header = ByteArray(8)
                if (input.read(header) != 8 || String(header, 0, 4, Charsets.US_ASCII) != "GGUF") false
                else {
                    val version = (header[4].toInt() and 0xff) or
                        ((header[5].toInt() and 0xff) shl 8) or
                        ((header[6].toInt() and 0xff) shl 16) or
                        ((header[7].toInt() and 0xff) shl 24)
                    version in 2..3
                }
            }
            require(headerValid) { "En-tête GGUF ou version non pris en charge." }

            val destination = File(root, "$checksum.gguf")
            if (destination.exists()) {
                require(destination.length() == copied && FileSha256.of(destination) == checksum) {
                    "Collision ou fichier de bibliothèque altéré."
                }
                runCatching { ensureDefaultManifest(destination, checksum, name) }
                cachedScan = null
                staging.delete()
                return ImportResult(destination, checksum, copied, true)
            }
            val installedCount = root.listFiles()?.count {
                it.isFile && it.name.matches(Regex("[a-fA-F0-9]{64}\\.gguf"))
            } ?: 0
            require(installedCount < MAX_MODELS) {
                "La bibliothèque atteint sa limite de $MAX_MODELS modèles."
            }
            val currentBytes = root.listFiles()?.filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) && it.name.length == 69 }?.sumOf { it.length() } ?: 0L
            val libraryBudget = minOf(MAX_LIBRARY_BYTES, root.totalSpace / 5L)
            require(copied <= libraryBudget - currentBytes) {
                "La bibliothèque ORION préservera son plafond de stockage (maximum 8 Gio ou 20 % du volume)."
            }
            try {
                java.nio.file.Files.move(
                    staging.toPath(), destination.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                val publishing = File(root, "$checksum.publish")
                FileOutputStream(publishing, false).use { output ->
                    staging.inputStream().use { it.copyTo(output, 256 * 1024) }
                    output.fd.sync()
                }
                require(FileSha256.of(publishing) == checksum) { "Vérification après copie échouée." }
                require(publishing.renameTo(destination)) { "Impossible de publier le modèle dans la bibliothèque." }
                staging.delete()
            }
            runCatching { ensureDefaultManifest(destination, checksum, name) }
            cachedScan = null
            return ImportResult(destination, checksum, copied, false)
        } finally {
            staging.delete()
        }
    }

    @Synchronized
    fun scan(): LocalModelInventory.ScanResult {
        cachedScan?.let { return it }
        val architecture = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        return LocalModelInventory.scan(root, architecture, maxModels = MAX_MODELS, maxTotalBytes = MAX_LIBRARY_BYTES)
            .also { cachedScan = it }
    }

    @Synchronized
    fun declareCapabilities(
        modelId: String,
        displayName: String,
        maxContextTokens: Int,
        tasks: Set<ModelTask>
    ): ModelCatalogEntry {
        val file = findById(modelId)
            ?: throw IllegalArgumentException("Modèle absent de la bibliothèque locale.")
        val architecture = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val updated = ModelManifestCodec.writeLocalDeclaration(
            file, displayName, maxContextTokens, tasks, architecture
        ) ?: throw IllegalArgumentException("Déclaration invalide; le manifeste précédent a été conservé.")
        cachedScan = null
        return updated
    }

    /** Retourne uniquement un inventaire déjà vérifié; ne déclenche jamais un hash massif en arrière-plan. */
    fun cachedEntries(): List<ModelCatalogEntry>? = cachedScan?.entries

    fun findById(modelId: String): File? {
        if (modelId.isBlank() || modelId.length > 80) return null
        val entry = scan().entries.firstOrNull { it.id == modelId } ?: return null
        val file = File(root, entry.fileName).canonicalFile
        return file.takeIf {
            it.parentFile == root.canonicalFile && it.isFile &&
                it.length() == entry.fileBytes
        }
    }
}
