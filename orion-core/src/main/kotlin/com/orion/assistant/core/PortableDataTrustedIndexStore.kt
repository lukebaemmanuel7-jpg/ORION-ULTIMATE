package com.orion.assistant.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermission
import java.security.PublicKey

/**
 * Atomic local persistence for an already signed trusted-index envelope.
 *
 * This store does not create or own signing keys. A caller supplies a pinned
 * public key for every read/write. The generation floor must be supplied from
 * independently protected state to obtain rollback resistance across restarts.
 */
class PortableDataTrustedIndexStore(rootDirectory: Path) {
    private val root: Path
    private val integrityDirectory: Path
    private val envelopeFile: Path
    private val stagingRoot: Path
    private val rootLock: PortableDataRootLock

    init {
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        stagingRoot = root.resolve(".orion-staging")
        Files.createDirectories(stagingRoot)
        require(!Files.isSymbolicLink(stagingRoot) && stagingRoot.toRealPath().startsWith(root))
        integrityDirectory = root.resolve(".orion-integrity")
        if (Files.exists(integrityDirectory, LinkOption.NOFOLLOW_LINKS)) {
            require(!Files.isSymbolicLink(integrityDirectory) &&
                Files.isDirectory(integrityDirectory, LinkOption.NOFOLLOW_LINKS)) {
                "Unsafe integrity metadata directory."
            }
        } else {
            Files.createDirectory(integrityDirectory)
        }
        require(integrityDirectory.toRealPath().startsWith(root))
        envelopeFile = integrityDirectory.resolve("trusted-index.orion")
        rootLock = PortableDataRootLock(root, stagingRoot)
    }

    /**
     * Verifies before writing, rejects lower/equal generations than the current
     * verified file, then atomically replaces the envelope. Equal generation is
     * rejected to make every accepted update an explicit monotonic transition.
     *
     * minimumGeneration must come from a separately protected monotonic store
     * when an attacker may replace this entire metadata directory with an older
     * valid signed envelope.
     */
    fun save(
        envelopeBytes: ByteArray,
        trustedPublicKey: PublicKey,
        minimumGeneration: Long = 0L
    ): PortableDataTrustedIndexSnapshot? {
        if (minimumGeneration < 0L || envelopeBytes.isEmpty() ||
            envelopeBytes.size > MAX_ENVELOPE_BYTES) return null
        // Snapshot caller-owned bytes once: verification and persistence must
        // operate on the exact same immutable byte sequence.
        val snapshotBytes = envelopeBytes.copyOf()
        val candidate = PortableDataTrustedIndexEnvelope.decodeAndVerify(
            snapshotBytes, trustedPublicKey, minimumGeneration
        ) ?: return null

        return rootLock.acquire().use {
            if (runCatching { ensureSafeMetadataPath() }.isFailure) return@use null
            if (Files.exists(envelopeFile, LinkOption.NOFOLLOW_LINKS)) {
                val currentBytes = readBounded() ?: return@use null
                val current = PortableDataTrustedIndexEnvelope.decodeAndVerify(
                    currentBytes, trustedPublicKey, minimumGeneration
                ) ?: return@use null
                if (candidate.generation <= current.generation) return@use null
            }
            if (!atomicReplace(snapshotBytes)) return@use null
            candidate
        }
    }

    /** Returns only a signature-verified snapshot; missing/corrupt files return null. */
    fun load(
        trustedPublicKey: PublicKey,
        minimumGeneration: Long = 0L
    ): PortableDataTrustedIndexSnapshot? {
        if (minimumGeneration < 0L) return null
        return rootLock.acquire().use {
            if (runCatching { ensureSafeMetadataPath() }.isFailure) return@use null
            val bytes = readBounded() ?: return@use null
            PortableDataTrustedIndexEnvelope.decodeAndVerify(
                bytes, trustedPublicKey, minimumGeneration
            )
        }
    }

    private fun ensureSafeMetadataPath() {
        require(!Files.isSymbolicLink(integrityDirectory) &&
            integrityDirectory.toRealPath().startsWith(root)) {
            "Integrity metadata directory changed or escaped the ORION root."
        }
        if (Files.exists(envelopeFile, LinkOption.NOFOLLOW_LINKS)) {
            require(!Files.isSymbolicLink(envelopeFile) &&
                Files.isRegularFile(envelopeFile, LinkOption.NOFOLLOW_LINKS)) {
                "Trusted-index path is not a regular file."
            }
        }
    }

    private fun readBounded(): ByteArray? {
        if (!Files.exists(envelopeFile, LinkOption.NOFOLLOW_LINKS)) return null
        if (Files.isSymbolicLink(envelopeFile) ||
            !Files.isRegularFile(envelopeFile, LinkOption.NOFOLLOW_LINKS)) return null
        val size = runCatching { Files.size(envelopeFile) }.getOrNull() ?: return null
        if (size !in 1..MAX_ENVELOPE_BYTES.toLong()) return null
        return runCatching { Files.readAllBytes(envelopeFile) }
            .getOrNull()
            ?.takeIf { it.size.toLong() == size && it.size <= MAX_ENVELOPE_BYTES }
    }

    private fun atomicReplace(bytes: ByteArray): Boolean {
        val temporary = try {
            Files.createTempFile(integrityDirectory, ".trusted-index-", ".tmp")
        } catch (_: Exception) { return false }
        return try {
            setPrivatePermissions(temporary)
            FileChannel.open(temporary, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try {
                Files.move(
                    temporary, envelopeFile,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                // Never silently downgrade to a non-atomic overwrite.
                return false
            }
            forceDirectoryBestEffort(integrityDirectory)
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { Files.deleteIfExists(temporary) }
        }
    }

    private fun setPrivatePermissions(path: Path) {
        runCatching {
            Files.setPosixFilePermissions(path, setOf(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE
            ))
        }
    }

    private fun forceDirectoryBestEffort(directory: Path) {
        runCatching {
            FileChannel.open(directory, StandardOpenOption.READ).use { it.force(true) }
        }
    }

    companion object {
        private const val MAX_ENVELOPE_BYTES = 1_060_000
    }
}
