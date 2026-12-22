package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Portable ORION_DATA ZIP. Restore is merge-only and validates SHA-256 before writing. */
class OrionDataBackup(private val context: Context) {
    companion object {
        private const val MANIFEST = "ORION_DATA_MANIFEST.json"
        private const val MAX_ENTRIES = 20_000
        private const val MAX_ENTRY_BYTES = 128L * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 1024L * 1024 * 1024
    }
    data class BackupResult(val uri: Uri, val files: Int, val bytes: Long, val excludedPaths: List<String> = emptyList())
    data class RestoreResult(val importedFiles: Int, val renamedFiles: Int, val bytes: Long, val excludedPaths: List<String> = emptyList())

    @Synchronized
    @Throws(IOException::class)
    fun exportTree(rootUri: Uri, destinationFolderUri: Uri, archiveName: String = "ORION_DATA_backup.zip"): BackupResult {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: throw IOException("Dossier ORION_DATA inaccessible.")
        val destination = DocumentFile.fromTreeUri(context, destinationFolderUri) ?: throw IOException("Destination inaccessible.")
        if (!root.canRead() || !destination.canWrite()) throw IOException("Autorisations insuffisantes.")
        val archive = destination.createFile("application/zip", archiveName) ?: throw IOException("Création ZIP impossible.")
        var count = 0
        var total = 0L
        val records = JSONArray()
        val excludedPaths = linkedSetOf<String>()
        try {
            val output = context.contentResolver.openOutputStream(archive.uri, "w") ?: throw IOException("Archive inaccessible.")
            ZipOutputStream(BufferedOutputStream(output)).use { zip ->
                fun visit(folder: DocumentFile, prefix: String, depth: Int) {
                    if (depth > 16) throw IOException("Arborescence trop profonde.")
                    folder.listFiles().sortedBy { it.name ?: "" }.forEach { child ->
                        val name = child.name ?: return@forEach
                        if (child.uri == archive.uri) return@forEach
                        if (prefix.isEmpty() && name in setOf("backups", "models")) {
                            excludedPaths.add("$name/")
                            return@forEach
                        }
                        if (child.isFile && name.startsWith("ORION_DATA_backup") &&
                            (name.endsWith(".zip", true) || name.endsWith(".orionenc", true))) return@forEach
                        val path = if (prefix.isEmpty()) name else "$prefix/$name"
                        if (child.isDirectory) {
                            zip.putNextEntry(ZipEntry("$path/")); zip.closeEntry()
                            visit(child, path, depth + 1)
                        } else {
                            if (++count > MAX_ENTRIES) throw IOException("Trop de fichiers.")
                            val input = context.contentResolver.openInputStream(child.uri) ?: throw IOException("Lecture impossible : $path")
                            val digest = MessageDigest.getInstance("SHA-256")
                            var size = 0L
                            zip.putNextEntry(ZipEntry(path))
                            BufferedInputStream(input).use { source ->
                                val buffer = ByteArray(32 * 1024)
                                while (true) {
                                    val n = source.read(buffer)
                                    if (n < 0) break
                                    size += n; total += n
                                    if (size > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) throw IOException("Limite de taille dépassée.")
                                    digest.update(buffer, 0, n); zip.write(buffer, 0, n)
                                }
                            }
                            zip.closeEntry()
                            records.put(JSONObject().put("path", path).put("size", size).put("sha256", digest.digest().hex()))
                        }
                    }
                }
                visit(root, "", 0)
                val manifest = JSONObject().put("format", "ORION_DATA_BACKUP").put("version", 1)
                    .put("created_at", System.currentTimeMillis()).put("files", records)
                    .put("excluded_paths", JSONArray(excludedPaths))
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            return BackupResult(archive.uri, count, total, excludedPaths.toList())
        } catch (e: Exception) {
            archive.delete()
            if (e is IOException) throw e
            throw IOException("Échec de sauvegarde.", e)
        }
    }



    private data class PrivateZip(val file: File, val files: Int, val bytes: Long, val excludedPaths: List<String>)

    /** Construit le ZIP temporaire dans le cache privé de l'application, jamais dans le dossier partagé. */
    private fun createPrivateZip(rootUri: Uri): PrivateZip {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: throw IOException("Dossier ORION_DATA inaccessible.")
        if (!root.canRead()) throw IOException("Lecture ORION_DATA impossible.")
        val temp = File.createTempFile("orion_backup_", ".zip", context.cacheDir)
        var count = 0
        var total = 0L
        val records = JSONArray()
        val excludedPaths = linkedSetOf<String>()
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(temp))).use { zip ->
                fun visit(folder: DocumentFile, prefix: String, depth: Int) {
                    if (depth > 16) throw IOException("Arborescence trop profonde.")
                    folder.listFiles().sortedBy { it.name ?: "" }.forEach { child ->
                        val name = child.name ?: return@forEach
                        if (prefix.isEmpty() && name in setOf("backups", "models")) {
                            excludedPaths.add("$name/")
                            return@forEach
                        }
                        if (child.isFile && name.startsWith("ORION_DATA_backup") &&
                            (name.endsWith(".zip", true) || name.endsWith(".orionenc", true))) return@forEach
                        val path = if (prefix.isEmpty()) name else "$prefix/$name"
                        if (child.isDirectory) {
                            zip.putNextEntry(ZipEntry("$path/")); zip.closeEntry()
                            visit(child, path, depth + 1)
                        } else {
                            if (++count > MAX_ENTRIES) throw IOException("Trop de fichiers.")
                            val input = context.contentResolver.openInputStream(child.uri)
                                ?: throw IOException("Lecture impossible : $path")
                            val digest = MessageDigest.getInstance("SHA-256")
                            var size = 0L
                            zip.putNextEntry(ZipEntry(path))
                            BufferedInputStream(input).use { source ->
                                val buffer = ByteArray(32 * 1024)
                                while (true) {
                                    val n = source.read(buffer)
                                    if (n < 0) break
                                    size += n; total += n
                                    if (size > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) throw IOException("Limite de taille dépassée.")
                                    digest.update(buffer, 0, n); zip.write(buffer, 0, n)
                                }
                            }
                            zip.closeEntry()
                            records.put(JSONObject().put("path", path).put("size", size).put("sha256", digest.digest().hex()))
                        }
                    }
                }
                visit(root, "", 0)
                val manifest = JSONObject().put("format", "ORION_DATA_BACKUP").put("version", 1)
                    .put("created_at", System.currentTimeMillis()).put("files", records)
                    .put("excluded_paths", JSONArray(excludedPaths))
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            return PrivateZip(temp, count, total, excludedPaths.toList())
        } catch (e: Exception) {
            temp.delete()
            if (e is IOException) throw e
            throw IOException("Création du ZIP privé impossible.", e)
        }
    }

    /** Sauvegarde AES-256-GCM avec une phrase secrète portable. */
    @Synchronized
    @Throws(IOException::class)
    fun exportEncryptedTree(rootUri: Uri, destinationFolderUri: Uri, passphrase: CharArray): BackupResult {
        var plain: PrivateZip? = null
        var encrypted: DocumentFile? = null
        try {
            validatePassphrase(passphrase)
            val archive = createPrivateZip(rootUri)
            plain = archive
            val destination = DocumentFile.fromTreeUri(context, destinationFolderUri)
                ?: throw IOException("Destination inaccessible.")
            val outputFile = destination.createFile("application/octet-stream", "ORION_DATA_backup_${System.currentTimeMillis()}.orionenc")
                ?: throw IOException("Impossible de créer la sauvegarde chiffrée.")
            encrypted = outputFile
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(128, iv))
            val input = FileInputStream(archive.file)
            val output = context.contentResolver.openOutputStream(outputFile.uri, "w")
                ?: throw IOException("Destination non inscriptible.")
            input.use { source ->
                output.use { raw ->
                    raw.write("ORIONENC1".toByteArray(Charsets.US_ASCII))
                    raw.write(salt)
                    raw.write(iv)
                    CipherOutputStream(BufferedOutputStream(raw), cipher).use { secure ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val n = source.read(buffer)
                            if (n < 0) break
                            secure.write(buffer, 0, n)
                        }
                    }
                }
            }
            return BackupResult(outputFile.uri, archive.files, archive.bytes, archive.excludedPaths)
        } catch (e: Exception) {
            encrypted?.delete()
            if (e is IOException) throw e
            throw IOException("Échec du chiffrement de la sauvegarde.", e)
        } finally {
            plain?.file?.delete()
            passphrase.fill('\u0000')
        }
    }

    /** Déchiffre dans le cache privé puis vérifie le ZIP avant toute restauration. */
    @Synchronized
    @Throws(IOException::class)
    fun importEncryptedArchive(rootUri: Uri, encryptedUri: Uri, passphrase: CharArray): RestoreResult {
        var temp: File? = null
        try {
            validatePassphrase(passphrase)
            val temporary = File.createTempFile("orion_restore_", ".zip", context.cacheDir)
            temp = temporary
            val input = context.contentResolver.openInputStream(encryptedUri) ?: throw IOException("Archive chiffrée illisible.")
            input.use { raw ->
                val magic = ByteArray(9)
                raw.readFully(magic)
                if (String(magic, Charsets.US_ASCII) != "ORIONENC1")
                    throw IOException("Format de sauvegarde chiffrée non reconnu.")
                val salt = ByteArray(16)
                val iv = ByteArray(12)
                raw.readFully(salt)
                raw.readFully(iv)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(128, iv))
                CipherInputStream(raw, cipher).use { secure ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var total = 0L
                        while (true) {
                            val n = secure.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > MAX_TOTAL_BYTES + 8L * 1024 * 1024) throw IOException("Sauvegarde trop volumineuse.")
                            output.write(buffer, 0, n)
                        }
                    }
                }
            }
            return importArchiveFromStream(rootUri) { FileInputStream(temporary) }
        } catch (e: Exception) {
            if (e is IOException) throw e
            throw IOException("Déchiffrement impossible : phrase secrète incorrecte ou archive altérée.", e)
        } finally {
            passphrase.fill('\u0000')
            temp?.delete()
        }
    }

    private fun InputStream.readFully(target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = read(target, offset, target.size - offset)
            if (count < 0) throw IOException("En-tête de sauvegarde tronqué.")
            offset += count
        }
    }

    private fun validatePassphrase(passphrase: CharArray) {
        if (passphrase.size < 10) throw IOException("Utilise une phrase secrète d'au moins 10 caractères.")
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, 310_000, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally { spec.clearPassword() }
    }

    @Synchronized
    @Throws(IOException::class)
    fun importArchive(rootUri: Uri, archiveUri: Uri): RestoreResult =
        importArchiveFromStream(rootUri) { context.contentResolver.openInputStream(archiveUri) }

    private fun importArchiveFromStream(rootUri: Uri, openArchive: () -> InputStream?): RestoreResult {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: throw IOException("Dossier ORION_DATA inaccessible.")
        if (!root.canWrite()) throw IOException("Dossier ORION_DATA non modifiable.")
        val actual = linkedMapOf<String, Pair<Long, String>>()
        var manifestText: String? = null
        var manifestSeen = false
        var total = 0L
        val first = openArchive() ?: throw IOException("Archive illisible.")
        try {
            ZipInputStream(BufferedInputStream(first)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == MANIFEST) {
                        if (manifestSeen) throw IOException("Manifeste dupliqué.")
                        manifestSeen = true
                        val bytes = zip.readBytes()
                        if (bytes.size > 4 * 1024 * 1024) throw IOException("Manifeste trop volumineux.")
                        manifestText = bytes.toString(Charsets.UTF_8)
                    } else if (!entry.isDirectory) {
                        val path = entry.name.replace('\\', '/')
                        val parts = path.split('/')
                        if (path.startsWith("/") || path.length > 512 || path.contains(":") ||
                            parts.any { part -> part.isBlank() || part == "." || part == ".." ||
                                part.length > 180 || part.any { ch -> ch.code < 32 || ch.code == 127 } }) {
                            throw IOException("Chemin dangereux.")
                        }
                        if (actual.size >= MAX_ENTRIES) throw IOException("Trop de fichiers.")
                        val digest = MessageDigest.getInstance("SHA-256")
                        var size = 0L
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            size += n; total += n
                            if (size > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) throw IOException("Limite de taille dépassée.")
                            digest.update(buffer, 0, n)
                        }
                        if (actual.put(path, size to digest.digest().hex()) != null) throw IOException("Entrée dupliquée : $path")
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (e: Exception) {
            if (e is IOException) throw e
            throw IOException("Archive invalide.", e)
        }
        // Refuse les conflits fichier/répertoire avant toute écriture dans ORION_DATA.
        actual.keys.forEach { path ->
            val parts = path.split('/')
            var parent = ""
            parts.dropLast(1).forEach { part ->
                parent = if (parent.isEmpty()) part else "$parent/$part"
                if (actual.containsKey(parent)) throw IOException("Conflit fichier/répertoire dans l'archive : $parent")
            }
        }
        val manifest = try { JSONObject(manifestText ?: "") } catch (e: Exception) {
            throw IOException("Manifeste absent ou invalide.", e)
        }
        if (manifest.optString("format") != "ORION_DATA_BACKUP" || manifest.optInt("version") != 1)
            throw IOException("Format de sauvegarde non reconnu.")
        val expected = linkedMapOf<String, Pair<Long, String>>()
        val files = manifest.optJSONArray("files") ?: throw IOException("Manifeste incomplet.")
        for (i in 0 until files.length()) {
            val item = files.optJSONObject(i) ?: throw IOException("Entrée de manifeste invalide.")
            val path = item.optString("path")
            val hash = item.optString("sha256")
            val size = item.optLong("size", -1)
            if (path.isBlank() || size < 0 || !hash.matches(Regex("[a-f0-9]{64}")) ||
                expected.put(path, size to hash) != null) throw IOException("Manifeste incohérent.")
        }
        if (expected != actual) throw IOException("Intégrité SHA-256 non vérifiée.")

        // Second pass: all archive contents are verified before the first destination write.
        var imported = 0
        var renamed = 0
        val second = openArchive() ?: throw IOException("Archive illisible.")
        try {
            ZipInputStream(BufferedInputStream(second)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name != MANIFEST) {
                        val safePath = entry.name.replace('\\', '/')
                        val parts = safePath.split('/')
                        val parent = parts.dropLast(1).fold(root) { folder, part ->
                            val found = folder.findFile(part)
                            when {
                                found != null && found.isDirectory -> found
                                found != null -> throw IOException("Conflit dossier/fichier : $part")
                                else -> folder.createDirectory(part) ?: throw IOException("Création de dossier impossible.")
                            }
                        }
                        val original = parts.last()
                        var target = original
                        if (parent.findFile(target) != null) {
                            val base = original.substringBeforeLast('.', original)
                            val ext = original.substringAfterLast('.', "").let { if (it.isBlank()) "" else ".$it" }
                            var suffix = 1
                            do { target = "${base}_restored_${suffix++}$ext" } while (parent.findFile(target) != null)
                            renamed++
                        } else imported++
                        val file = parent.createFile("application/octet-stream", target)
                            ?: throw IOException("Création de fichier impossible : $target")
                        try {
                            val sink = context.contentResolver.openOutputStream(file.uri, "w") ?: throw IOException("Écriture impossible.")
                            val digest = MessageDigest.getInstance("SHA-256")
                            var copied = 0L
                            sink.use { out ->
                                val buffer = ByteArray(32 * 1024)
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n < 0) break
                                    copied += n
                                    digest.update(buffer, 0, n)
                                    out.write(buffer, 0, n)
                                }
                            }
                            val expectedEntry = expected[safePath]
                            if (expectedEntry == null || expectedEntry.first != copied ||
                                expectedEntry.second != digest.digest().hex()) {
                                throw IOException("Vérification du fichier restauré échouée : ${safePath}")
                            }
                        } catch (e: Exception) {
                            file.delete()
                            throw e
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (e: Exception) {
            if (e is IOException) throw e
            throw IOException("Restauration interrompue; les fichiers déjà restaurés sont conservés.", e)
        }
        val excluded = manifest.optJSONArray("excluded_paths") ?: JSONArray()
        val excludedPaths = (0 until excluded.length()).mapNotNull { excluded.optString(it).takeIf(String::isNotBlank) }
        return RestoreResult(imported, renamed, total, excludedPaths)
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
}
