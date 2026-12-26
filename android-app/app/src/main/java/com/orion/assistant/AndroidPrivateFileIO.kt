package com.orion.assistant

import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions

/** Shared fail-closed private file operations for Android encrypted stores. */
internal object AndroidPrivateFileIO {
    fun ensurePrivateDirectory(directory: File) {
        val path = directory.toPath().toAbsolutePath().normalize()
        Files.createDirectories(path)
        require(!Files.isSymbolicLink(path) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            "Encrypted storage directory is not a safe directory."
        }
        setPrivatePermissions(path, directory = true)
    }

    fun atomicWrite(target: File, payload: ByteArray) {
        val targetPath = target.toPath().toAbsolutePath().normalize()
        val parent = targetPath.parent ?: error("Encrypted file has no parent directory.")
        ensurePrivateDirectory(parent.toFile())
        require(!Files.isSymbolicLink(targetPath)) { "Symbolic encrypted-file target rejected." }
        if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            require(Files.isRegularFile(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                "Encrypted-file target is not a regular file."
            }
        }
        val temporary = createPrivateTempFile(parent, ".${target.name}.", ".tmp")
        try {
            FileChannel.open(
                temporary,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING,
                LinkOption.NOFOLLOW_LINKS
            ).use { channel ->
                val buffer = ByteBuffer.wrap(payload)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            require(!Files.isSymbolicLink(targetPath)) { "Symbolic encrypted-file target rejected." }
            Files.move(
                temporary,
                targetPath,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            runCatching {
                FileChannel.open(parent, StandardOpenOption.READ).use { it.force(true) }
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    fun readSafe(file: File, maxBytes: Long, minBytes: Long = 0L): ByteArray {
        val path = file.toPath()
        require(!Files.isSymbolicLink(path)) { "Symbolic encrypted-file source rejected." }
        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            "Encrypted-file source is not a regular file."
        }
        val size = Files.size(path)
        require(size in minBytes..maxBytes) { "Encrypted-file size is outside the permitted range." }
        return Files.readAllBytes(path).also {
            require(it.size.toLong() == size) { "Encrypted-file size changed while reading." }
        }
    }

    private fun createPrivateTempFile(parent: java.nio.file.Path, prefix: String, suffix: String): java.nio.file.Path {
        val path = try {
            Files.createTempFile(
                parent,
                prefix,
                suffix,
                PosixFilePermissions.asFileAttribute(filePermissions)
            )
        } catch (_: UnsupportedOperationException) {
            Files.createTempFile(parent, prefix, suffix)
        }
        try {
            setPrivatePermissions(path, directory = false)
            require(!Files.isSymbolicLink(path) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            return path
        } catch (failure: Throwable) {
            runCatching { Files.deleteIfExists(path) }
            throw failure
        }
    }

    private fun setPrivatePermissions(path: java.nio.file.Path, directory: Boolean) {
        val expected = if (directory) directoryPermissions else filePermissions
        try {
            Files.setPosixFilePermissions(path, expected)
            check(Files.getPosixFilePermissions(path) == expected) {
                "Private encrypted-storage permissions could not be verified."
            }
        } catch (_: UnsupportedOperationException) {
            val file = path.toFile()
            val secured = file.setReadable(false, false) &&
                file.setWritable(false, false) &&
                (!directory || file.setExecutable(false, false)) &&
                file.setReadable(true, true) &&
                file.setWritable(true, true) &&
                (!directory || file.setExecutable(true, true))
            check(secured) { "Private encrypted-storage permissions could not be enforced." }
        }
    }

    private val filePermissions = setOf(
        PosixFilePermission.OWNER_READ,
        PosixFilePermission.OWNER_WRITE
    )
    private val directoryPermissions = filePermissions + PosixFilePermission.OWNER_EXECUTE
}
