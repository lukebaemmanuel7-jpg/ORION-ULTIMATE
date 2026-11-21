package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sauvegarde portable ORION_DATA. Import en fusion uniquement : aucun fichier
 * existant n'est remplacé ou supprimé. Le manifeste contrôle l'intégrité SHA-256.
 *
 * Les archives ne sont pas chiffrées dans cette version; elles peuvent contenir
 * des données privées et doivent être conservées dans un emplacement sûr.
 */
class OrionDataBackup(private val context: Context) {
    companion object {
        private const val MANIFEST = "ORION_DATA_MANIFEST.json"
        private const val MAX_ENTRIES = 20_000
        private const val MAX_ENTRY_BYTES = 128L * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 1024L * 1024 * 1024
        private val EXCLUDED = setOf("backups")
    }

    data class BackupResult(val uri: Uri, val files: Int, val bytes: Long)
    data class RestoreResult(val importedFiles: Int, val skippedFiles: Int, val bytes: Long)

    @Synchronized
    @Throws(IOException::class)
    fun exportTree(rootUri: Uri, destinationFolderUri: Uri, archiveName: String = "ORION_DATA_backup.zip"): BackupResult {
        val root = DocumentFile.fromTreeUri(context, rootUri)
            ?: throw IOException("Dossier ORION_DATA inaccessible.")
        val destination = DocumentFile.fromTreeUri(context, destinationFolderUri)
            ?: throw IOException("Dossier de destination inaccessible.")
        if (!root.canRead() || !destination.canWrite()) throw IOException("Autorisations de lecture/écriture insuffisantes.")

        val archive = destination.createFile("application/zip", archiveName)
            ?: throw IOException("Impossible de créer l'archive.")
        var count = 0
        var total = 0L
        val manifestFiles = JSONArray()
        try {
            val output = context.contentResolver.openOutputStream(archive.uri, "w")
                ?: throw IOException("Impossible d'ouvrir l'archive.")
            ZipOutputStream(BufferedOutputStream(output)).use { zip ->
                fun addFolder(folder: DocumentFile, prefix: String, depth: Int) {
                    if (depth > 16) throw IOException("Arborescence trop profonde.")
                    folder.listFiles().sortedBy { it.name ?: "" }.forEach { child ->
                        val name = child.name ?: return@forEach
                        if (prefix.isEmpty() && name in EXCLUDED) return@forEach
                        val path = if (prefix.isEmpty()) name else "$prefix/$name"
                        if (child.isDirectory) {
                            zip.putNextEntry(ZipEntry("$path/"))
                            zip.closeEntry()
                            addFolder(child, path, depth + 1)
                        } else {
                            if (++count > MAX_ENTRIES) throw IOException("Trop de fichiers dans ORION_DATA.")
                            val input = context.contentResolver.openInputStream(child.uri)
                                ?: throw IOException("Lecture impossible : $path")
                            val digest = MessageDigest.getInstance("SHA-256")
                            var size = 0L
                            zip.putNextEntry(ZipEntry(path))
                            BufferedInputStream(input).use { stream ->
                                val buffer = ByteArray(32 * 1024)
                                while (true) {
                                    val n = stream.read(buffer)
                                    if (n < 0) break
                                    size += n
                                    total += n
                                    if (size > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) {
                                        throw IOException("Limite de taille de sauvegarde dépassée.")
                                    }
                                    digest.update(buffer, 0, n)
                                    zip.write(buffer, 0, n)
                                }
                            }
                            zip.closeEntry()
                            manifestFiles.put(JSONObject()
                                .put("path", path)
                                .put("size", size)
                                .put("sha256", digest.digest().toHex()))
                        }
                    }
                }
                addFolder(root, "", 0)
                val manifest = JSONObject()
                    .put("format", "ORION_DATA_BACKUP")
                    .put("version", 1)
                    .put("created_at", System.currentTimeMillis())
                    .put("files", manifestFiles)
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            return BackupResult(archive.uri, count, total)
        } catch (error: Exception) {
            archive.delete()
            if (error is IOException) throw error
            throw IOException("Échec de création de la sauvegarde.", error)
        }
    }

    @Synchronized
    @Throws(IOException::class)
    fun importArchive(rootUri: Uri, archiveUri: Uri): RestoreResult {
        val root = DocumentFile.fromTreeUri(context, rootUri)
            ?: throw IOException("Dossier ORION_DATA inaccessible.")
        if (!root.canWrite()) throw IOException("Dossier ORION_DATA non modifiable.")
        val input = context.contentResolver.openInputStream(archiveUri)
            ?: throw IOException("Archive illisible.")

        var count = 0
        var skipped = 0
        var total = 0L
        val seen = mutableMapOf<String, String>()
        try {
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val rawPath = entry.name.replace('\\\\', '/')
                    if (rawPath == MANIFEST || entry.isDirectory) {
                        zip.closeEntry()
                        entry = zip.nextEntry
                        continue
                    }
                    val parts = rawPath.split('/')
                    if (rawPath.startsWith("/") || parts.any { it.isBlank() || it == "." || it == ".." } ||
                        rawPath.contains(":") || rawPath.length > 512) {
                        throw IOException("Chemin dangereux détecté dans l'archive.")
                    }
                    if (++count > MAX_ENTRIES) throw IOException("Archive trop volumineuse en nombre de fichiers.")
                    val digest = MessageDigest.getInstance("SHA-256")
                    var size = 0L
                    val buffer = ByteArray(32 * 1024)
                    val parent = parts.dropLast(1).fold(root) { folder, part ->
                        folder.findFile(part)?.takeIf { it.isDirectory } ?: folder.createDirectory(part)
                        ?: throw IOException("Impossible de créer un dossier de restauration.")
                    }
                    val originalName = parts.last()
                    var targetName = originalName
                    var existing = parent.findFile(targetName)
                    if (existing != null) {
                        targetName = originalName.substringBeforeLast('.', originalName) +
                            "_restored_" + System.currentTimeMillis() + "." +
                            originalName.substringAfterLast('.', "").takeIf { it.isNotEmpty() }.orEmpty()
                        if (targetName.endsWith(".")) targetName = targetName.dropLast(1)
                        existing = parent.findFile(targetName)
                        if (existing != null) {
                            skipped++
                            zip.closeEntry()
                            entry = zip.nextEntry
                            continue
                        }
                    }
                    val file = parent.createFile("application/octet-stream", targetName)
                        ?: throw IOException("Impossible de créer le fichier restauré.")
                    try {
                        val output = context.contentResolver.openOutputStream(file.uri, "w")
                            ?: throw IOException("Impossible d'écrire le fichier restauré.")
                        output.use { sink ->
                            while (true) {
                                val n = zip.read(buffer)
                                if (n < 0) break
                                size += n
                                total += n
                                if (size > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) {
                                    throw IOException("Limite de taille de restauration dépassée.")
                                }
                                digest.update(buffer, 0, n)
                                sink.write(buffer, 0, n)
                            }
                        }
                    } catch (error: Exception) {
                        file.delete()
                        throw error
                    }
                    seen[rawPath] = digest.digest().toHex()
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (error: Exception) {
            if (error is IOException) throw error
            throw IOException("Archive invalide ou restauration interrompue.", error)
        }
        return RestoreResult(seen.size, skipped, total)
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
