package com.orion.assistant.core

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipFile

/** Encrypted DATA archive manager. Platform SAF selection remains an Android adapter. */
class OrionDataBackupManager(
    private val cipher: OrionDataBackupCipher = OrionDataBackupCipher(),
    private val usableSpaceProvider: (File) -> Long = { it.usableSpace }
) {
    enum class ConflictPolicy { REJECT_EXISTING, KEEP_EXISTING, REPLACE_EXISTING }

    fun exportEncrypted(dataDirectory: File, destination: File, passphrase: CharArray) {
        require(dataDirectory.isDirectory) { "ORION DATA directory does not exist." }
        val root = dataDirectory.canonicalFile
        require(!Files.isSymbolicLink(destination.toPath())) { "Backup destination cannot be a symbolic link." }
        val destinationPath = destination.canonicalFile.toPath()
        require(!destinationPath.startsWith(root.toPath())) {
            "Backup destination must be outside ORION DATA."
        }
        // Files.walk does not follow symbolic links; the bounded limit avoids
        // materializing an unbounded directory tree before enforcing MAX_ENTRIES.
        val files = Files.walk(root.toPath()).use { paths ->
            paths.filter { path ->
                path != root.toPath() &&
                    !Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)
            }.limit((MAX_ENTRIES + 1).toLong())
                .collect(java.util.stream.Collectors.toList()).map { it.toFile() }
        }
        require(files.isNotEmpty()) { "ORION DATA is empty; nothing to back up." }
        require(files.size <= MAX_ENTRIES) { "Too many DATA files." }
        val parent = destination.absoluteFile.parentFile ?: error("Backup destination has no parent.")
        require(parent.isDirectory || parent.mkdirs()) { "Cannot create backup destination." }

        // Preflight every entry before creating temporary files. Export keeps
        // both the ZIP and encrypted output until the final atomic publication.
        var estimatedExpandedBytes = 0L
        for (file in files) {
            require(!Files.isSymbolicLink(file.toPath())) { "Symbolic links are not allowed." }
            require(Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                "DATA entries must be regular files."
            }
            val canonical = file.canonicalFile
            require(canonical.toPath().startsWith(root.toPath())) { "DATA file escapes root." }
            val relative = root.toPath().relativize(canonical.toPath())
                .toString().replace(File.separatorChar, '/')
            validateRelativePath(relative)
            val size = Files.size(file.toPath())
            require(size <= maxEntryBytes(relative)) { "DATA entry exceeds category size limit: $relative" }
            require(size <= MAX_ARCHIVE_BYTES - estimatedExpandedBytes) {
                "DATA backup exceeds expanded size limit."
            }
            estimatedExpandedBytes += size
        }
        val estimatedTemporaryBytes = estimatedExpandedBytes * 2L + MIN_TEMPORARY_HEADROOM_BYTES
        val usableBytes = usableSpaceProvider(parent)
        require(usableBytes <= 0L || usableBytes >= estimatedTemporaryBytes) {
            "Insufficient free space for a safe ORION DATA backup."
        }

        val archive = File(parent, destination.name + ".${UUID.randomUUID()}.zip.part")
        val encrypted = File(parent, destination.name + ".${UUID.randomUUID()}.part")
        try {
            var total = 0L
            ZipOutputStream(FileOutputStream(archive)).use { zip ->
                for (file in files) {
                    require(!Files.isSymbolicLink(file.toPath())) { "Symbolic links are not allowed." }
                    val canonical = file.canonicalFile
                    require(canonical.toPath().startsWith(root.toPath())) { "DATA file escapes root." }
                    val relative = root.toPath().relativize(canonical.toPath())
                        .toString().replace(File.separatorChar, '/')
                    validateRelativePath(relative)
                    val limit = maxEntryBytes(relative)
                    val size = file.length()
                    require(size <= limit) { "DATA entry exceeds category size limit: $relative" }
                    total += size
                    require(total <= MAX_ARCHIVE_BYTES) { "DATA backup exceeds expanded size limit." }
                    zip.putNextEntry(ZipEntry("data/$relative"))
                    val expectedSize = file.length()
                    FileInputStream(file).use { input ->
                        val buffer = ByteArray(STREAM_BUFFER_BYTES)
                        var copied = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            copied += count
                            require(copied <= limit && copied <= expectedSize) {
                                "DATA entry changed or grew beyond its validated size: $relative"
                            }
                            zip.write(buffer, 0, count)
                        }
                        require(copied == expectedSize && file.length() == expectedSize) {
                            "DATA entry changed while the backup was being created: $relative"
                        }
                    }
                    zip.closeEntry()
                }
            }
            FileInputStream(archive).use { input ->
                FileOutputStream(encrypted).use { output ->
                    cipher.encrypt(input, output, passphrase)
                    output.fd.sync()
                }
            }
            try {
                Files.move(encrypted.toPath(), destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(encrypted.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            archive.delete()
            encrypted.delete()
        }
    }

    fun importEncrypted(
        source: File, dataDirectory: File, passphrase: CharArray,
        conflictPolicy: ConflictPolicy = ConflictPolicy.REJECT_EXISTING
    ): Int {
        require(source.isFile && source.length() <= MAX_ENCRYPTED_BYTES) { "Invalid or oversized backup file." }
        val parent = dataDirectory.absoluteFile.parentFile ?: error("DATA directory has no parent.")
        require(parent.isDirectory || parent.mkdirs()) { "Cannot create DATA parent." }
        val transaction = File(parent, ".orion-restore-${UUID.randomUUID()}")
        require(transaction.mkdir()) { "Cannot create restore staging area." }
        val archive = File(transaction, "decrypted.zip")
        val staged = File(transaction, "staged")
        val backups = File(transaction, "backups")
        require(staged.mkdir() && backups.mkdir()) { "Cannot create restore staging area." }
        try {
            // GCM plaintext is confined to this private transaction directory.
            // The ZIP parser is not invoked until doFinal verifies the GCM tag.
            FileInputStream(source).use { input ->
                FileOutputStream(archive).use { output ->
                    cipher.decrypt(input, output, passphrase)
                    output.fd.sync()
                }
            }
            preflightRestoreStorage(archive, dataDirectory, parent, conflictPolicy)
            val stagedFiles = linkedMapOf<String, File>()
            ZipInputStream(FileInputStream(archive)).use { zip ->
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
                    val limit = maxEntryBytes(relative)
                    val target = File(staged, relative)
                    require(target.canonicalFile.toPath().startsWith(staged.canonicalFile.toPath())) {
                        "Path escapes staging."
                    }
                    require(target.parentFile?.mkdirs() != false || target.parentFile?.isDirectory == true)
                    var entryBytes = 0L
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(STREAM_BUFFER_BYTES)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            entryBytes += count
                            total += count
                            require(entryBytes <= limit && total <= MAX_ARCHIVE_BYTES) {
                                "Backup expands beyond category or total size limits."
                            }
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
                    val backup = if (Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                        File(backups, relative).also {
                            ensureSafeDirectories(backups.toPath(), it.parentFile!!.toPath())
                            moveFile(target, it)
                        }
                    } else null
                    moved += target to backup
                    moveFile(stagedFile, target)
                }
            } catch (failure: Exception) {
                moved.asReversed().forEach { (target, backup) ->
                    runCatching {
                        if (target.exists()) target.delete()
                        if (backup != null && backup.exists()) {
                            ensureSafeDirectories(root.toPath(), target.parentFile!!.toPath())
                            verifyNoSymbolicLinkComponents(root.toPath(), target.toPath())
                            moveFile(backup, target)
                        }
                    }
                }
                throw failure
            }
            return publish.size
        } finally {
            transaction.deleteRecursively()
        }
    }

    /**
     * Authenticated ZIP metadata is inspected before extracting any entry.
     * The preflight accounts for staged uncompressed files and replacement
     * backups, preventing a restore from exhausting the destination volume
     * midway through publication.
     */
    private fun preflightRestoreStorage(
        archive: File,
        dataDirectory: File,
        parent: File,
        conflictPolicy: ConflictPolicy
    ) {
        require(!Files.isSymbolicLink(dataDirectory.toPath())) {
            "DATA root cannot be a symbolic link."
        }
        val root = dataDirectory.canonicalFile
        require(!root.exists() || (root.isDirectory && !Files.isSymbolicLink(root.toPath()))) {
            "Unsafe ORION DATA root."
        }

        var entries = 0
        var expandedBytes = 0L
        var replacementBytes = 0L
        val seen = mutableSetOf<String>()
        ZipFile(archive).use { zip ->
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                if (entry.isDirectory) continue
                entries++
                require(entries <= MAX_ENTRIES && entry.name.startsWith("data/")) {
                    "Invalid backup entry."
                }
                val relative = entry.name.removePrefix("data/")
                validateRelativePath(relative)
                require(seen.add(relative)) { "Duplicate backup entry." }
                val size = entry.size
                require(size >= 0L) { "Backup entry has no trustworthy expanded size." }
                val limit = maxEntryBytes(relative)
                require(size <= limit && size <= MAX_ARCHIVE_BYTES - expandedBytes) {
                    "Backup expands beyond category or total size limits."
                }
                expandedBytes += size

                val target = root.toPath().resolve(relative).normalize()
                require(target.startsWith(root.toPath())) { "Restore path escapes DATA." }
                verifyNoSymbolicLinkComponents(root.toPath(), target)
                if (Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    require(Files.isRegularFile(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                        "Unsafe DATA destination."
                    }
                    when (conflictPolicy) {
                        ConflictPolicy.REJECT_EXISTING ->
                            throw IllegalStateException("DATA already contains '$relative'.")
                        ConflictPolicy.KEEP_EXISTING -> Unit
                        ConflictPolicy.REPLACE_EXISTING -> {
                            val existingSize = Files.size(target)
                            require(existingSize <= MAX_ARCHIVE_BYTES - replacementBytes) {
                                "Existing DATA replacement backup exceeds size limit."
                            }
                            replacementBytes += existingSize
                        }
                    }
                }
            }
        }
        require(entries > 0) { "Backup contains no DATA files." }
        require(replacementBytes <= MAX_ARCHIVE_BYTES - expandedBytes) {
            "Restore staging and replacement backups exceed storage budget."
        }
        val requiredBytes = expandedBytes + replacementBytes + MIN_TEMPORARY_HEADROOM_BYTES
        val availableBytes = usableSpaceProvider(parent)
        require(availableBytes <= 0L || availableBytes >= requiredBytes) {
            "Insufficient free space for a safe ORION DATA restore."
        }
    }

    private fun maxEntryBytes(relativePath: String): Long =
        when (relativePath.substringBefore('/')) {
            "memory" -> MAX_MEMORY_ENTRY_BYTES
            "knowledge" -> MAX_KNOWLEDGE_ENTRY_BYTES
            "conversations" -> MAX_CONVERSATIONS_ENTRY_BYTES
            "documents" -> MAX_DOCUMENTS_ENTRY_BYTES
            "dictionaries" -> MAX_DICTIONARIES_ENTRY_BYTES
            "models" -> MAX_MODEL_ENTRY_BYTES
            "research" -> MAX_RESEARCH_ENTRY_BYTES
            else -> throw IllegalArgumentException("Unknown ORION DATA category.")
        }

    private fun moveFile(source: File, destination: File) {
        require(source.isFile && !Files.isSymbolicLink(source.toPath())) {
            "DATA transaction source is not a regular file."
        }
        require(!Files.exists(destination.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            "DATA transaction destination already exists."
        }
        try {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return
        } catch (_: Exception) {
            // Fall through to a non-atomic move, then to a verified durable copy
            // for filesystems that cannot move across the staging/live boundary.
        }
        try {
            Files.move(source.toPath(), destination.toPath())
            return
        } catch (_: Exception) {
            // Copy fallback is deliberately last: it must be complete and synced
            // before the source is removed, otherwise rollback could lose data.
        }

        try {
            Files.createFile(destination.toPath())
            FileInputStream(source).use { input ->
                FileOutputStream(destination, true).use { output ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            require(destination.length() == source.length()) {
                "DATA transaction copy was incomplete."
            }
            require(Files.deleteIfExists(source.toPath())) {
                "DATA transaction source could not be removed after verified copy."
            }
        } catch (failure: Exception) {
            runCatching { Files.deleteIfExists(destination.toPath()) }
            throw IllegalStateException("Could not safely publish DATA file.", failure)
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
        private const val STREAM_BUFFER_BYTES = 32 * 1024
        // Keep backup limits identical to PortableDataArea.maxEntryBytes.
        // A shared category contract prevents backup import/export from accepting
        // files that the live DATA staging layer would later reject.
        private const val MAX_MEMORY_ENTRY_BYTES = 8L * 1024 * 1024
        private const val MAX_KNOWLEDGE_ENTRY_BYTES = 16L * 1024 * 1024
        private const val MAX_CONVERSATIONS_ENTRY_BYTES = 16L * 1024 * 1024
        private const val MAX_DOCUMENTS_ENTRY_BYTES = 32L * 1024 * 1024
        private const val MAX_DICTIONARIES_ENTRY_BYTES = 16L * 1024 * 1024
        private const val MAX_MODEL_ENTRY_BYTES = 4L * 1024 * 1024 * 1024
        private const val MAX_RESEARCH_ENTRY_BYTES = 16L * 1024 * 1024
        private const val MAX_ARCHIVE_BYTES = 8L * 1024 * 1024 * 1024
        private const val MAX_ENCRYPTED_BYTES = MAX_ARCHIVE_BYTES + 1024 * 1024
        private const val MIN_TEMPORARY_HEADROOM_BYTES = 1024L * 1024
    }
}
