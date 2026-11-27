package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sauvegarde des fichiers ORION.
 * Les fichiers chiffrés restent liés à la clé Android Keystore de l'appareil :
 * cette archive est donc une sauvegarde de transfert de fichiers, pas encore
 * une migration déchiffrable vers un nouvel appareil.
 */
class OrionBackupEngine(context: Context) {
    private val app = context.applicationContext
    private val layout = OrionStorageLayout(app)

    fun restoreFrom(source: Uri): Result<Int> = runCatching {
        val stage = File(app.cacheDir, "orion-restore-${UUID.randomUUID()}").apply { mkdirs() }
        require(stage.isDirectory) { "Impossible de préparer la restauration temporaire." }
        val moved = mutableListOf<File>()
        try {
            var restored = 0
            var totalBytes = 0L
            val seen = HashSet<String>()
            val allowed = setOf("memory", "knowledge", "documents", "dictionaries", "models")
            val input = app.contentResolver.openInputStream(source)
                ?: error("Impossible d'ouvrir la sauvegarde.")
            input.use { raw ->
                ZipInputStream(raw).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (!entry.isDirectory) {
                            val parts = entry.name.replace('\\\\', '/').split('/')
                            require(parts.size >= 3 && parts[0] == "ORION_DATA" && parts[1] in allowed) {
                                "Archive refusée : chemin non autorisé."
                            }
                            require(parts.none { it.isBlank() || it == "." || it == ".." }) {
                                "Archive refusée : chemin invalide."
                            }
                            val relative = parts.drop(1).joinToString("/")
                            require(seen.add(relative)) { "Archive refusée : fichier en double." }
                            val staged = File(stage, relative).canonicalFile
                            require(staged.path.startsWith(stage.canonicalPath + File.separator)) {
                                "Archive refusée : sortie du dossier temporaire."
                            }
                            require(staged.parentFile?.let { it.mkdirs() || it.isDirectory } == true) {
                                "Impossible de préparer un fichier de restauration."
                            }
                            staged.outputStream().use { output ->
                                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                var entryBytes = 0L
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read < 0) break
                                    entryBytes += read
                                    totalBytes += read
                                    require(entryBytes <= MAX_ENTRY_BYTES && totalBytes <= MAX_RESTORE_BYTES) {
                                        "Sauvegarde trop volumineuse ou entrée anormale."
                                    }
                                    output.write(buffer, 0, read)
                                }
                            }
                            restored++
                            require(restored <= MAX_RESTORE_ENTRIES) { "Trop de fichiers dans la sauvegarde." }
                        }
                        zip.closeEntry()
                    }
                }
            }
            require(restored > 0) { "La sauvegarde ne contient aucun fichier ORION reconnu." }

            // Refuser tout écrasement : une restauration ne doit jamais remplacer
            // silencieusement les souvenirs, documents ou modèles déjà présents.
            for (relative in seen) {
                val destination = File(layout.root, relative).canonicalFile
                require(destination.path.startsWith(layout.root.canonicalPath + File.separator)) {
                    "Archive refusée : chemin de destination invalide."
                }
                require(!destination.exists()) {
                    "Restauration interrompue : ${destination.name} existe déjà. Exporte ou déplace d'abord les données existantes."
                }
            }

            // Déplacement après validation complète. En cas d'échec, retirer uniquement
            // les nouveaux fichiers déjà copiés ; ne jamais toucher aux données préexistantes.
            for (relative in seen) {
                val staged = File(stage, relative)
                val destination = File(layout.root, relative)
                require(destination.parentFile?.let { it.mkdirs() || it.isDirectory } == true) {
                    "Impossible de créer le dossier de destination."
                }
                staged.copyTo(destination, overwrite = false)
                moved.add(destination)
            }
            restored
        } catch (error: Exception) {
            moved.asReversed().forEach { runCatching { it.delete() } }
            throw error
        } finally {
            stage.deleteRecursively()
        }
    }

    fun exportTo(destination: Uri): Result<Int> = runCatching {
        val output = app.contentResolver.openOutputStream(destination)
            ?: error("Impossible d'ouvrir la destination de sauvegarde.")
        var count = 0
        output.use { raw ->
            ZipOutputStream(BufferedOutputStream(raw)).use { zip ->
                val included = listOf(layout.memory, layout.knowledge, layout.documents,
                    layout.dictionaries, layout.models)
                included.forEach { folder ->
                    if (folder.exists()) folder.walkTopDown()
                        .filter { it.isFile }
                        .forEach { file ->
                            val relative = file.relativeTo(layout.root).path.replace(File.separatorChar, '/')
                            zip.putNextEntry(ZipEntry("ORION_DATA/$relative"))
                            file.inputStream().use { input -> input.copyTo(zip) }
                            zip.closeEntry()
                            count++
                        }
                }
                zip.finish()
            }
        }
        count
    }

    companion object {
        private const val MAX_RESTORE_ENTRIES = 10_000
        private const val MAX_ENTRY_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_RESTORE_BYTES = 3L * 1024L * 1024L * 1024L
    }
}
