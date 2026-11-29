package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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

    /**
     * Exporte les modèles vérifiés et leurs sidecars dans une archive portable.
     * Aucun chemin absolu ni chemin fourni par l'archive n'est jamais extrait.
     */
    @Synchronized
    fun exportArchive(destination: Uri): Int {
        val entries = scan().entries
        val output = context.contentResolver.openOutputStream(destination, "w")
            ?: throw IllegalArgumentException("Impossible de créer l'archive de sauvegarde.")
        var exported = 0
        ZipOutputStream(output.buffered()).use { zip ->
            entries.forEach { entry ->
                val model = findById(entry.id)
                    ?: throw IllegalStateException("Un modèle a changé depuis l'inventaire.")
                require(FileSha256.of(model) == entry.sha256) {
                    "Intégrité modifiée pendant l'export : ${entry.displayName}"
                }
                zip.putNextEntry(ZipEntry(model.name))
                model.inputStream().use { it.copyTo(zip, 256 * 1024) }
                zip.closeEntry()
                val sidecar = ModelManifestCodec.sidecarFor(model)
                if (sidecar.isFile && sidecar.length() in 1L..ModelManifestCodec.MAX_MANIFEST_BYTES) {
                    zip.putNextEntry(ZipEntry(sidecar.name))
                    sidecar.inputStream().use { it.copyTo(zip, 16 * 1024) }
                    zip.closeEntry()
                }
                exported++
            }
        }
        return exported
    }

    /**
     * Importe une archive ORION sans extraction libre. Seuls les noms SHA-256
     * attendus sont acceptés; tous les modèles sont validés avant publication.
     */
    @Synchronized
    fun importArchive(source: Uri): Int {
        val stage = File(root, ".archive-stage-${System.nanoTime()}").apply {
            require(mkdirs()) { "Impossible de créer l'espace temporaire d'import." }
        }
        val stagedModels = linkedMapOf<String, File>()
        val stagedSidecars = linkedMapOf<String, File>()
        var totalBytes = 0L
        var entryCount = 0
        val published = mutableListOf<File>()
        try {
            val input = context.contentResolver.openInputStream(source)
                ?: throw IllegalArgumentException("Impossible de lire l'archive.")
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val item = zip.nextEntry ?: break
                    entryCount++
                    require(entryCount <= MAX_MODELS * 2) { "Archive trop complexe." }
                    require(!item.isDirectory) { "Les dossiers ne sont pas autorisés dans l'archive." }
                    val name = item.name
                    val archiveEntry = PortableModelArchivePolicy.parse(name)
                        ?: throw IllegalArgumentException("Entrée d'archive interdite : $name")
                    val isModel = archiveEntry.kind == PortableArchiveEntryKind.MODEL
                    val isSidecar = archiveEntry.kind == PortableArchiveEntryKind.MANIFEST
                    val key = archiveEntry.modelFileName
                    if (isModel) require(!stagedModels.containsKey(name)) { "Modèle dupliqué dans l'archive." }
                    if (isSidecar) require(!stagedSidecars.containsKey(key)) { "Manifeste dupliqué dans l'archive." }
                    val limit = if (isModel) MAX_MODEL_BYTES else ModelManifestCodec.MAX_MANIFEST_BYTES
                    val target = File(stage, name)
                    var copied = 0L
                    FileOutputStream(target, false).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            copied += count
                            totalBytes += count
                            require(copied <= limit) { "Entrée trop volumineuse : $name" }
                            require(totalBytes <= MAX_LIBRARY_BYTES) { "Archive supérieure à 8 Gio." }
                            require(root.usableSpace > MIN_FREE_BYTES) {
                                "Import interrompu pour préserver 512 Mio libres."
                            }
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                    require(copied > 0L) { "Entrée vide : $name" }
                    if (isModel) stagedModels[name] = target else stagedSidecars[key] = target
                    zip.closeEntry()
                }
            }
            require(stagedModels.isNotEmpty()) { "L'archive ne contient aucun modèle GGUF." }
            require(stagedModels.size <= MAX_MODELS) { "L'archive dépasse la limite de 32 modèles." }
            require(stagedSidecars.keys.all { it in stagedModels.keys }) {
                "L'archive contient un manifeste sans modèle correspondant."
            }

            stagedModels.forEach { (name, model) ->
                val expected = name.removeSuffix(".gguf").lowercase(Locale.ROOT)
                require(FileSha256.of(model) == expected) { "SHA-256 incorrect pour $name." }
                val headerValid = model.inputStream().use { stream ->
                    val header = ByteArray(8)
                    if (stream.read(header) != 8 || String(header, 0, 4, Charsets.US_ASCII) != "GGUF") false
                    else {
                        val version = (header[4].toInt() and 0xff) or
                            ((header[5].toInt() and 0xff) shl 8) or
                            ((header[6].toInt() and 0xff) shl 16) or
                            ((header[7].toInt() and 0xff) shl 24)
                        version in 2..3
                    }
                }
                require(headerValid) { "En-tête GGUF invalide : $name." }
                stagedSidecars[name]?.let { stagedManifest ->
                    require(stagedManifest.canonicalFile == ModelManifestCodec.sidecarFor(model).canonicalFile) {
                        "Chemin de manifeste incohérent pour $name."
                    }
                    require(ModelManifestCodec.decode(model)?.sha256 == expected) {
                        "Manifeste invalide ou non lié au modèle $name."
                    }
                }
            }

            val current = root.listFiles()?.filter { it.isFile && it.name.endsWith(".gguf") } ?: emptyList()
            val currentBytes = current.sumOf { it.length() }
            val libraryBudget = minOf(MAX_LIBRARY_BYTES, root.totalSpace / 5L)
            require(current.size + stagedModels.keys.count { !File(root, it).exists() } <= MAX_MODELS) {
                "La bibliothèque dépasserait 32 modèles."
            }
            require(totalBytes <= libraryBudget - currentBytes) {
                "La bibliothèque dépasserait son plafond de stockage."
            }

            stagedModels.forEach { (name, staged) ->
                val destination = File(root, name)
                if (destination.exists()) {
                    require(destination.length() == staged.length() &&
                        FileSha256.of(destination) == name.removeSuffix(".gguf")) {
                        "Le modèle existant $name est altéré."
                    }
                    return@forEach
                }
                val stagedManifest = ModelManifestCodec.sidecarFor(staged)
                val destinationManifest = ModelManifestCodec.sidecarFor(destination)
                require(!destinationManifest.exists()) {
                    "Un manifeste orphelin existe déjà pour $name; restauration interrompue sans écrasement."
                }
                try {
                    java.nio.file.Files.move(staged.toPath(), destination.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    java.nio.file.Files.move(staged.toPath(), destination.toPath())
                }
                published.add(destination)
                if (stagedManifest.isFile) {
                    try {
                        java.nio.file.Files.move(stagedManifest.toPath(), destinationManifest.toPath(),
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                        java.nio.file.Files.move(stagedManifest.toPath(), destinationManifest.toPath())
                    }
                    published.add(destinationManifest)
                } else {
                    // Enregistre le chemin avant écriture pour que le rollback nettoie
                    // aussi un sidecar partiellement publié en cas d'erreur.
                    published.add(destinationManifest)
                    ensureDefaultManifest(destination, name.removeSuffix(".gguf"), name)
                }
            }
            cachedScan = null
            return published.count { it.name.endsWith(".gguf") }
        } catch (error: Throwable) {
            published.asReversed().forEach { runCatching { it.delete() } }
            throw error
        } finally {
            stage.deleteRecursively()
        }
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
