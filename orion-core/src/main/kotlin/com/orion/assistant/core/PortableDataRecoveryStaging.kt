package com.orion.assistant.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID

fun interface PortableDataRecoverySourceReader {
    fun open(sourceId: String): InputStream
}

/** Verified recovery bytes isolated from live data/. Closing removes only this private session. */
class PortableDataRecoveryStagedFile internal constructor(
    val targetPath: String,
    val sourceId: String,
    val sizeBytes: Long,
    val sha256: String,
    val stagedPath: Path,
    private val sessionDirectory: Path
) : AutoCloseable {
    private var closed = false

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        deleteRecoveryTree(sessionDirectory)
    }
}

/**
 * Reopens a selected source, streams it into a fresh isolated staging directory,
 * verifies actual bytes and reads the staged file back. Never writes under data/
 * and deliberately exposes no publish/restore method.
 */
class PortableDataRecoveryStaging(
    private val stagingRoot: Path,
    private val maxTotalBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES
) {
    init { require(maxTotalBytes in 1..PortableDataPathPolicy.MAX_BUNDLE_BYTES) }

    fun stage(
        candidate: PortableDataRecoveryCandidate,
        expected: PortableDataExpectedFile,
        sourceReader: PortableDataRecoverySourceReader
    ): PortableDataRecoveryStagedFile {
        require(candidate.trust != PortableDataRecoveryTrust.UNVERIFIED) {
            "Unverified recovery source cannot be staged."
        }
        require(candidate.sourceId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,95}"))) {
            "Invalid recovery source identifier."
        }
        val target = candidate.targetPath
        require(target.startsWith("data/")) { "Recovery target must be rooted in data/." }
        val parsed = PortableDataPathPolicy.parse(target.removePrefix("data/"))
        require(parsed != null && parsed.normalizedPath == target) {
            "Recovery target path is not canonical."
        }
        require(expected.sizeBytes >= 0L &&
            expected.sizeBytes <= parsed.area.maxEntryBytes &&
            expected.sizeBytes <= maxTotalBytes) { "Expected size exceeds a staging quota." }
        require(expected.sha256.matches(SHA256_PATTERN)) { "Invalid expected SHA-256." }
        require(candidate.sizeBytes == expected.sizeBytes &&
            candidate.sha256 == expected.sha256) {
            "Candidate metadata does not match trusted expected fingerprint."
        }

        Files.createDirectories(stagingRoot)
        require(!Files.isSymbolicLink(stagingRoot) &&
            Files.isDirectory(stagingRoot, LinkOption.NOFOLLOW_LINKS)) {
            "Recovery staging root is not a safe directory."
        }
        val canonicalRoot = stagingRoot.toRealPath()
        val session = Files.createTempDirectory(canonicalRoot, "recovery-${UUID.randomUUID()}-")
        try {
            require(session.toRealPath().parent == canonicalRoot) {
                "Recovery staging session escaped its root."
            }
            val payloadRoot = session.resolve("payload")
            Files.createDirectory(payloadRoot)
            val destination = payloadRoot.resolve(parsed.relativePath).normalize()
            require(destination.startsWith(payloadRoot)) { "Recovery path escaped staging." }
            createSafeParents(payloadRoot, destination.parent)

            val digest = MessageDigest.getInstance("SHA-256")
            var count = 0L
            sourceReader.open(candidate.sourceId).use { input ->
                FileChannel.open(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
                    val bytes = ByteArray(BUFFER_SIZE)
                    while (true) {
                        var read = input.read(bytes)
                        if (read < 0) break
                        if (read == 0) {
                            val single = input.read()
                            if (single < 0) break
                            bytes[0] = single.toByte()
                            read = 1
                        }
                        val next = count + read.toLong()
                        require(next >= count && next <= expected.sizeBytes && next <= maxTotalBytes) {
                            "Recovery source exceeded trusted size or staging quota."
                        }
                        digest.update(bytes, 0, read)
                        val buffer = ByteBuffer.wrap(bytes, 0, read)
                        while (buffer.hasRemaining()) output.write(buffer)
                        count = next
                    }
                    output.force(true)
                }
            }
            val actualHash = digest.digest().toHex()
            require(count == expected.sizeBytes && actualHash == expected.sha256) {
                "Recovery source bytes do not match trusted expected fingerprint."
            }
            require(Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS) &&
                !Files.isSymbolicLink(destination) &&
                Files.size(destination) == expected.sizeBytes &&
                sha256File(destination) == expected.sha256) {
                "Staged recovery payload failed read-back verification."
            }
            return PortableDataRecoveryStagedFile(
                target, candidate.sourceId, count, actualHash, destination, session
            )
        } catch (failure: Throwable) {
            runCatching { deleteRecoveryTree(session) }
            throw failure
        }
    }

    private fun createSafeParents(base: Path, parent: Path) {
        require(parent.normalize().startsWith(base.normalize()))
        var current = base
        for (part in base.relativize(parent)) {
            current = current.resolve(part)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                require(!Files.isSymbolicLink(current) &&
                    Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    "Unsafe recovery staging directory."
                }
            } else Files.createDirectory(current)
        }
    }

    private fun sha256File(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private companion object {
        const val BUFFER_SIZE = 32 * 1024
        val SHA256_PATTERN = Regex("[a-f0-9]{64}")
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

private fun deleteRecoveryTree(path: Path) {
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
    Files.walk(path).use { paths ->
        paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
    }
}
