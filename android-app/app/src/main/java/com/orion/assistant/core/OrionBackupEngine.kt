package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sauvegarde portable des données ORION.
 * Exclut volontairement les secrets d'authentification et les journaux techniques.
 */
class OrionBackupEngine(context: Context) {
    private val app = context.applicationContext
    private val layout = OrionStorageLayout(app)

    fun restoreFrom(source: Uri): Result<Int> = runCatching {
        val input = app.contentResolver.openInputStream(source)
            ?: error("Impossible d'ouvrir la sauvegarde.")
        var restored = 0
        var totalBytes = 0L
        val allowed = setOf("memory", "knowledge", "documents", "dictionaries", "models")
        input.use { raw ->
            ZipInputStream(raw).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val parts = entry.name.replace('\\', '/').split('/')
                        require(parts.size >= 3 && parts[0] == "ORION_DATA" && parts[1] in allowed) {
                            "Archive refusée : chemin non autorisé."
                        }
                        require(parts.none { it.isBlank() || it == "." || it == ".." }) {
                            "Archive refusée : chemin invalide."
                        }
                        val relative = parts.drop(1).joinToString(File.separator)
                        val target = File(layout.root, relative).canonicalFile
                        require(target.path.startsWith(layout.root.canonicalPath + File.separator)) {
                            "Archive refusée : sortie du dossier ORION."
                        }
                        target.parentFile?.mkdirs()
                        target.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val read = zip.read(buffer)
                                if (read < 0) break
                                totalBytes += read
                                require(totalBytes <= MAX_RESTORE_BYTES) { "Sauvegarde trop volumineuse." }
                                output.write(buffer, 0, read)
                            }
                        }
                        restored++
                        require(restored <= MAX_RESTORE_ENTRIES) { "Trop de fichiers dans la sauvegarde." }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        restored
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
        private const val MAX_RESTORE_BYTES = 5L * 1024L * 1024L * 1024L
    }
}
