package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Encrypted DATA archive manager. Platform SAF selection remains an Android adapter. */
class OrionDataBackupManager(private val cipher: OrionDataBackupCipher = OrionDataBackupCipher()) {
    enum class ConflictPolicy { REJECT_EXISTING, KEEP_EXISTING, REPLACE_EXISTING }

    fun exportEncrypted(dataDirectory: File, destination: File, passphrase: CharArray) {
        require(dataDirectory.isDirectory) { "ORION DATA directory does not exist." }
        val root = dataDirectory.canonicalFile
        val archive = ByteArrayOutputStream()
        ZipOutputStream(archive).use { zip ->
            val files = root.walkTopDown().filter { it.isFile }.toList()
            require(files.isNotEmpty()) { "ORION DATA is empty; nothing to back up." }
            require(files.size <= MAX_ENTRIES) { "Too many DATA files." }
            var total = 0L
            for (file in files) {
                require(!Files.isSymbolicLink(file.toPath())) { "Symbolic links are not allowed." }
                val canonical = file.canonicalFile
                require(canonical.toPath().startsWith(root.toPath())) { "DATA file escapes root." }
                val relative = root.toPath().relativize(canonical.toPath()).toString().replace(File.separatorChar, '/')
                validateRelativePath(relative)
                total += file.length()
                require(total <= MAX_ARCHIVE_BYTES) { "DATA backup exceeds size limit." }
                zip.putNextEntry(ZipEntry("data/$relative"))
                FileInputStream(file).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        val encrypted = cipher.encrypt(archive.toByteArray(), passphrase)
        val parent = destination.absoluteFile.parentFile ?: error("Backup destination has no parent.")
        require(parent.isDirectory || parent.mkdirs()) { "Cannot create backup destination." }
        val temporary = File(parent, destination.name + ".${UUID.randomUUID()}.part")
        try {
            FileOutputStream(temporary).use { it.write(encrypted); it.fd.sync() }
            try {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally { temporary.delete() }
    }

    fun importEncrypted(
        source: File, dataDirectory: File, passphrase: CharArray,
        conflictPolicy: ConflictPolicy = ConflictPolicy.REJECT_EXISTING
    ): Int {
        require(source.isFile && source.length() <= MAX_ENCRYPTED_BYTES) { "Invalid or oversized backup file." }
        val decrypted = cipher.decrypt(source.readBytes(), passphrase)
        val parent = dataDirectory.absoluteFile.parentFile ?: error("DATA directory has no parent.")
        require(parent.isDirectory || parent.mkdirs()) { "Cannot create DATA parent." }
        val transaction = File(parent, ".orion-restore-${UUID.randomUUID()}")
        val staged = File(transaction, "staged")
        val backups = File(transaction, "backups")
        require(staged.mkdirs() && backups.mkdirs()) { "Cannot create restore staging area." }
        try {
            val stagedFiles = linkedMapOf<String, File>()
            ZipInputStream(ByteArrayInputStream(decrypted)).use { zip ->
                var total = 0L
                var entries = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) { zip.closeEntry(); continue }
                    entries++
                    require(entries <= MAX_ENTRIES && entry.name.startsWith("data/")) { "Invalid backup entry." }
                    val relative = entry.name.removePrefix("data/")
                    validateRelativePath(relative)
                    require(relative !in stagedFiles) { "Duplicate backup entry." }
                    val target = File(staged, relative)
                    require(target.canonicalFile.toPath().startsWith(staged.canonicalFile.toPath())) { "Path escapes staging." }
                    require(target.parentFile?.mkdirs() != false || target.parentFile?.isDirectory == true)
                    var entryBytes = 0L
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            entryBytes += count; total += count
                            require(entryBytes <= MAX_ENTRY_BYTES && total <= MAX_ARCHIVE_BYTES) { "Backup expands beyond limits." }
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                    stagedFiles[relative] = target
                    zip.closeEntry()
                }
            }
            require(stagedFiles.isNotEmpty()) { "Backup contains no DATA files." }
            require(!Files.isSymbolicLink(dataDirectory.toPath())) { "DATA root cannot be a symbolic link." }
            val root = dataDirectory.canonicalFile
            if (!root.exists()) require(root.mkdir()) { "Cannot create ORION DATA directory." }
            require(root.isDirectory && !Files.isSymbolicLink(root.toPath())) { "Unsafe ORION DATA root." }
            val publish = stagedFiles.filter { (relative, _) ->
                val target = File(root, relative)
                val targetPath = target.toPath().toAbsolutePath().normalize()
                require(targetPath.startsWith(root.toPath())) { "Restore path escapes DATA." }
                verifyNoSymbolicLinkComponents(root.toPath(), targetPath)
                if (!Files.exists(targetPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) true else {
                    require(Files.isRegularFile(targetPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                        "Unsafe DATA destination."
                    }
                    when (conflictPolicy) {
                        ConflictPolicy.REJECT_EXISTING -> throw IllegalStateException("DATA already contains '$relative'.")
                        ConflictPolicy.KEEP_EXISTING -> false
                        ConflictPolicy.REPLACE_EXISTING -> true
                    }
                }
            }
            val moved = mutableListOf<Pair<File, File?>>()
            try {
                for ((relative, stagedFile) in publish) {
                    val target = File(root, relative)
                    ensureSafeDirectories(root.toPath(), target.parentFile!!.toPath())
                    verifyNoSymbolicLinkComponents(root.toPath(), target.toPath())
                    val backup = if (Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) File(backups, relative).also {
                        ensureSafeDirectories(backups.toPath(), it.parentFile!!.toPath())
                        moveFile(target, it)
                    } else null
                    moved += target to backup
                    moveFile(stagedFile, target)
                }
            } catch (failure: Exception) {
                moved.asReversed().forEach { (target, backup) ->
                    runCatching {
                        if (target.exists()) target.delete()
                        if (backup != null && backup.exists()) {
                            target.parentFile?.mkdirs()
                            moveFile(backup, target)
                        }
                    }
                }
                throw failure
            }
            return publish.size
        } finally { transaction.deleteRecursively() }
    }

    private fun moveFile(source: File, destination: File) {
        try {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            require(source.renameTo(destination) || run {
                source.copyTo(destination, overwrite = false)
                source.delete()
            }) { "Could not publish DATA file." }
        }
    }

    private fun validateRelativePath(path: String) {
        require(path.isNotBlank() && path.length <= 512)
        require(!path.startsWith('/') && '\\' !in path && ':' !in path)
        require(path.none { it.code < 0x20 || it.code == 0x7f })
        val parts = path.split('/')
        require(parts.size in 2..12 && parts.all {
            it.isNotBlank() && it != "." && it != ".." && it.length <= 128 &&
                !it.endsWith('.') && !it.endsWith(' ')
        })
        require(parts.first() in setOf(
            "memory", "knowledge", "conversations", "documents",
            "dictionaries", "models", "research"
        )) { "Unknown ORION DATA category." }
    }

    private fun verifyNoSymbolicLinkComponents(base: java.nio.file.Path, target: java.nio.file.Path) {
        require(target.normalize().startsWith(base.normalize())) { "Path escapes DATA root." }
        var current = base
        for (part in base.relativize(target.normalize())) {
            current = current.resolve(part)
            require(!Files.isSymbolicLink(current)) { "Symbolic link in DATA restore path." }
        }
    }

    private fun ensureSafeDirectories(base: java.nio.file.Path, parent: java.nio.file.Path) {
        require(parent.normalize().startsWith(base.normalize())) { "Directory escapes DATA root." }
        var current = base
        for (part in base.relativize(parent.normalize())) {
            current = current.resolve(part)
            if (Files.exists(current, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                require(!Files.isSymbolicLink(current) &&
                    Files.isDirectory(current, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    "Unsafe DATA directory component."
                }
            } else {
                Files.createDirectory(current)
            }
        }
    }

    companion object {
        private const val MAX_ENTRIES = 4096
        private const val MAX_ENTRY_BYTES = 8L * 1024 * 1024
        private const val MAX_ARCHIVE_BYTES = 48L * 1024 * 1024
        private const val MAX_ENCRYPTED_BYTES = 64L * 1024 * 1024 + 128
    }
}
