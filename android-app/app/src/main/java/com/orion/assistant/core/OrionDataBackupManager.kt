package com.orion.assistant.core

import com.orion.assistant.AndroidPrivateFileIO
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Encrypted DATA archive manager. Private vault and internal metadata use separate backup contracts. */
class OrionDataBackupManager(private val cipher: OrionDataBackupCipher = OrionDataBackupCipher()) {
    enum class ConflictPolicy { REJECT_EXISTING, KEEP_EXISTING, REPLACE_EXISTING }

    fun exportEncrypted(dataDirectory: File, destination: File, passphrase: CharArray) {
        require(!Files.isSymbolicLink(dataDirectory.toPath()) && dataDirectory.isDirectory) {
            "ORION DATA directory is absent or unsafe."
        }
        val root = dataDirectory.canonicalFile
        require(dataDirectory.absoluteFile.toPath().normalize() == root.toPath()) {
            "DATA root path contains a symbolic ancestor."
        }
        val archive = WipingByteArrayOutputStream()
        try {
            ZipOutputStream(archive).use { zip ->
                val files = collectPortableFiles(root)
                require(files.isNotEmpty()) { "ORION DATA is empty; nothing to back up." }
                require(files.size <= MAX_ENTRIES) { "Too many DATA files." }
                var total = 0L
                for ((relative, file) in files) {
                    validateRelativePath(relative)
                    zip.putNextEntry(ZipEntry("data/$relative"))
                    FileInputStream(file).use { input ->
                        val buffer = ByteArray(16 * 1024)
                        var entryBytes = 0L
                        try {
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                entryBytes += count
                                total += count
                                require(entryBytes <= MAX_ENTRY_BYTES && total <= MAX_ARCHIVE_BYTES) {
                                    "DATA backup exceeds size limit."
                                }
                                zip.write(buffer, 0, count)
                            }
                        } finally {
                            buffer.fill(0)
                        }
                    }
                    zip.closeEntry()
                }
            }
            val plaintext = archive.toByteArray()
            val encrypted = try {
                cipher.encrypt(plaintext, passphrase)
            } finally {
                plaintext.fill(0)
                archive.wipe()
            }
            try {
                val parent = destination.absoluteFile.parentFile ?: error("Backup destination has no parent.")
                require(parent.isDirectory || parent.mkdirs()) { "Cannot create backup destination." }
                AndroidPrivateFileIO.atomicWrite(destination, encrypted, secureParent = false)
            } finally {
                encrypted.fill(0)
            }
        } finally {
            archive.wipe()
        }
    }

    fun importEncrypted(
        source: File, dataDirectory: File, passphrase: CharArray,
        conflictPolicy: ConflictPolicy = ConflictPolicy.REJECT_EXISTING
    ): Int {
        require(!Files.isSymbolicLink(source.toPath())) { "Symbolic backup source rejected." }
        val encrypted = AndroidPrivateFileIO.readSafe(source, MAX_ENCRYPTED_BYTES)
        val decrypted = try {
            cipher.decrypt(encrypted, passphrase)
        } finally {
            encrypted.fill(0)
        }
        var transaction: File? = null
        var preserveRecovery = false
        try {
            require(!Files.isSymbolicLink(dataDirectory.toPath())) { "Symbolic DATA root rejected." }
            require(dataDirectory.absoluteFile.toPath().normalize() == dataDirectory.canonicalFile.toPath()) {
                "DATA root path contains a symbolic ancestor."
            }
            val parent = dataDirectory.absoluteFile.parentFile ?: error("DATA directory has no parent.")
            require(parent.isDirectory || parent.mkdirs()) { "Cannot create DATA parent." }
            require(parent.absoluteFile.toPath().normalize() == parent.canonicalFile.toPath()) {
                "DATA parent path contains a symbolic ancestor."
            }
            val transactionDir = AndroidPrivateFileIO.createPrivateTempDirectory(parent, ".orion-restore-")
            transaction = transactionDir
            val staged = File(transactionDir, "staged")
            val backups = File(transactionDir, "backups")
            AndroidPrivateFileIO.ensurePrivateDirectory(staged)
            AndroidPrivateFileIO.ensurePrivateDirectory(backups)
            val stagedFiles = linkedMapOf<String, File>()
            ZipInputStream(ByteArrayInputStream(decrypted)).use { zip ->
                var total = 0L
                var entries = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries++
                    require(entries <= MAX_ENTRIES && entry.name.startsWith("data/")) { "Invalid backup entry." }
                    val relative = entry.name.removePrefix("data/").removeSuffix("/")
                    if (entry.isDirectory) {
                        validateRelativeDirectory(relative)
                        zip.closeEntry()
                        continue
                    }
                    validateRelativePath(relative)
                    require(relative !in stagedFiles) { "Duplicate backup entry." }
                    val target = File(staged, relative)
                    require(target.canonicalFile.toPath().startsWith(staged.canonicalFile.toPath())) {
                        "Path escapes staging."
                    }
                    val targetParent = target.parentFile ?: error("Staged file has no parent.")
                    AndroidPrivateFileIO.ensurePrivateDirectory(targetParent)
                    require(target.createNewFile()) { "Duplicate staged path." }
                    AndroidPrivateFileIO.ensurePrivateFile(target)
                    var entryBytes = 0L
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        try {
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                entryBytes += count
                                total += count
                                require(entryBytes <= MAX_ENTRY_BYTES && total <= MAX_ARCHIVE_BYTES) {
                                    "Backup expands beyond limits."
                                }
                                output.write(buffer, 0, count)
                            }
                            output.fd.sync()
                        } finally {
                            buffer.fill(0)
                        }
                    }
                    stagedFiles[relative] = target
                    zip.closeEntry()
                }
            }
            require(stagedFiles.isNotEmpty()) { "Backup contains no DATA files." }
            AndroidPrivateFileIO.ensurePrivateDirectory(dataDirectory)
            val root = dataDirectory.canonicalFile
            val publish = stagedFiles.filter { (relative, _) ->
                validateRelativePath(relative)
                val target = File(root, relative)
                require(target.canonicalFile.toPath().startsWith(root.toPath())) { "Restore path escapes DATA." }
                require(!Files.isSymbolicLink(target.toPath())) { "Symbolic DATA destination rejected." }
                if (!target.exists()) true else {
                    require(target.isFile) { "Unsafe DATA destination." }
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
                    val targetParent = target.parentFile ?: error("DATA target has no parent.")
                    ensureDataDirectory(root, targetParent)
                    val backup = if (target.exists()) {
                        val backupFile = File(backups, relative)
                        val backupParent = backupFile.parentFile ?: error("Backup target has no parent.")
                        AndroidPrivateFileIO.ensurePrivateDirectory(backupParent)
                        moveFile(target, backupFile)
                        backupFile
                    } else null
                    moved += target to backup
                    moveFile(stagedFile, target)
                }
            } catch (failure: Exception) {
                val rollbackFailures = mutableListOf<Throwable>()
                moved.asReversed().forEach { (target, backup) ->
                    try {
                        if (target.exists() || Files.isSymbolicLink(target.toPath())) {
                            require(!Files.isSymbolicLink(target.toPath())) { "Rollback target became a symbolic link." }
                            require(target.delete()) { "Could not remove partially restored DATA file." }
                        }
                        if (backup != null && backup.exists()) {
                            val targetParent = target.parentFile ?: error("Rollback target has no parent.")
                            AndroidPrivateFileIO.ensurePrivateDirectory(targetParent)
                            moveFile(backup, target)
                        }
                    } catch (rollbackFailure: Throwable) {
                        rollbackFailures += rollbackFailure
                    }
                }
                if (rollbackFailures.isNotEmpty()) {
                    preserveRecovery = true
                    val partial = IllegalStateException(
                        "Restauration partielle : fichiers de récupération conservés dans ${transactionDir.absolutePath}.",
                        failure
                    )
                    rollbackFailures.forEach(partial::addSuppressed)
                    throw partial
                }
                throw failure
            }
            return publish.size
        } finally {
            decrypted.fill(0)
            val transactionDir = transaction
            if (!preserveRecovery && transactionDir != null && transactionDir.exists()) {
                require(transactionDir.deleteRecursively()) {
                    "Impossible de nettoyer le répertoire privé de restauration : ${transactionDir.absolutePath}"
                }
            }
        }
    }

    private fun collectPortableFiles(root: File): List<Pair<String, File>> {
        val rootPath = root.toPath()
        val result = mutableListOf<Pair<String, File>>()
        Files.walk(rootPath).use { paths ->
            val iterator = paths.iterator()
            while (iterator.hasNext()) {
                val path = iterator.next()
                if (path == rootPath) continue
                val relative = rootPath.relativize(path).toString().replace(File.separatorChar, '/')
                require(!Files.isSymbolicLink(path)) { "Symbolic links are not allowed in portable DATA." }
                val area = relative.substringBefore('/')
                if (area in SNAPSHOT_EXCLUDED_AREAS) continue
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    validateRelativeDirectory(relative)
                } else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    validateRelativePath(relative)
                    result += relative to path.toFile()
                } else {
                    throw IllegalArgumentException("Unsupported object in DATA tree.")
                }
            }
        }
        return result
    }

    private fun validateRelativeDirectory(path: String) {
        require(path.isNotBlank() && path.length <= 512)
        require(!path.startsWith('/') && '\\' !in path && path.indexOf(0.toChar()) < 0)
        val parts = path.split('/')
        require(parts.size <= 12 && parts.all { it.isNotBlank() && it != "." && it != ".." && it.length <= 128 })
        val top = parts.first()
        require(top !in SNAPSHOT_EXCLUDED_AREAS)
        if (parts.size == 1) {
            require(PortableDataArea.fromDirectory(top) != null) { "Unknown DATA area." }
        } else {
            require(PortableDataPathPolicy.parse("$path/placeholder") != null) { "Invalid DATA directory." }
        }
    }

    private fun validateRelativePath(path: String) {
        require(path.isNotBlank() && path.length <= 512)
        require(!path.startsWith('/') && '\\' !in path && path.indexOf(0.toChar()) < 0)
        val parts = path.split('/')
        require(parts.size <= 12 && parts.all { it.isNotBlank() && it != "." && it != ".." && it.length <= 128 })
        require(PortableDataPathPolicy.parse(path) != null) { "DATA path is outside the portable data policy." }
    }

    private fun ensureDataDirectory(root: File, directory: File) {
        val rootPath = root.toPath().toAbsolutePath().normalize()
        val targetPath = directory.toPath().toAbsolutePath().normalize()
        require(targetPath.startsWith(rootPath)) { "DATA directory escapes its root." }
        var current = rootPath
        for (segment in rootPath.relativize(targetPath)) {
            current = current.resolve(segment)
            require(!Files.isSymbolicLink(current)) { "Symbolic DATA directory rejected." }
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(current)
            require(Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                "DATA path component is not a directory."
            }
            AndroidPrivateFileIO.ensurePrivateDirectory(current.toFile())
        }
    }

    private fun moveFile(source: File, destination: File) {
        require(!Files.isSymbolicLink(source.toPath()) && Files.isRegularFile(source.toPath(), LinkOption.NOFOLLOW_LINKS))
        require(!Files.isSymbolicLink(destination.toPath()))
        Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    private class WipingByteArrayOutputStream : ByteArrayOutputStream() {
        fun wipe() {
            buf.fill(0)
            reset()
        }
    }

    companion object {
        private val SNAPSHOT_EXCLUDED_AREAS = setOf("vault", "metadata")
        private const val MAX_ENTRIES = 4096
        private const val MAX_ENTRY_BYTES = 8L * 1024 * 1024
        private const val MAX_ARCHIVE_BYTES = 48L * 1024 * 1024
        private const val MAX_ENCRYPTED_BYTES = 64L * 1024 * 1024 + 128
    }
}
