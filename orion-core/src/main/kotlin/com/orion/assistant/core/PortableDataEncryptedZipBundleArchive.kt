package com.orion.assistant.core

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermissions
import java.util.Comparator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import javax.crypto.SecretKey

/**
 * Passphrase-protected envelope around the existing signed ZIP v1 format.
 *
 * The inner ZIP remains independently signed. The outer envelope provides
 * cross-device AES-256-GCM confidentiality using PBKDF2-HMAC-SHA256. The
 * passphrase is never persisted. Decryption is always staged privately and the
 * inner ZIP signature is verified before its payload can be published.
 */
object PortableDataEncryptedZipBundleArchive {
    private val magic = "ORION-ENCRYPTED-DATA-ZIP\n1\n".toByteArray(Charsets.US_ASCII)
    private const val ITERATIONS = PortableDataPassphraseKeyDerivation.DEFAULT_ITERATIONS
    private const val MAX_ARCHIVE_BYTES = PortableDataPathPolicy.MAX_BUNDLE_BYTES

    data class ExportResult(
        val bundleId: String,
        val files: Int,
        val encryptedBytes: Long,
        val archive: Path
    )

    fun export(
        dataRoot: Path,
        destination: Path,
        signingPrivateKey: PrivateKey,
        signingPublicKey: PublicKey,
        passphrase: CharArray,
        createdAtEpochMillis: Long = System.currentTimeMillis()
    ): ExportResult {
        require(passphrase.size in 12..1024)
        val sourceRoot = dataRoot.toRealPath()
        require(!Files.isSymbolicLink(dataRoot) && Files.isDirectory(sourceRoot, LinkOption.NOFOLLOW_LINKS))
        val target = destination.toAbsolutePath().normalize()
        val parent = target.parent ?: error("Archive destination needs a parent.")
        Files.createDirectories(parent)
        // A lexical startsWith check is insufficient when a parent component is
        // a symlink. Resolve it before creating either temporary archive.
        val realParent = parent.toRealPath()
        require(!realParent.startsWith(sourceRoot)) {
            "The archive destination must resolve outside the data/ source tree."
        }
        val safeTarget = realParent.resolve(target.fileName)
        require(!Files.exists(safeTarget, LinkOption.NOFOLLOW_LINKS) ||
            !Files.isSymbolicLink(safeTarget))
        val stagingDirectory = createPrivateStagingDirectory(sourceRoot)
        var plainZip: Path? = null
        var temporary: Path? = null
        val salt = ByteArray(PortableDataPassphraseKeyDerivation.SALT_BYTES).also(SecureRandom()::nextBytes)
        try {
            val plainZipPath = createPrivateStagingFile(stagingDirectory, ".orion-plain-", ".zip.part")
            plainZip = plainZipPath
            val encryptedTemporary = createPrivateStagingFile(realParent, ".${safeTarget.fileName}.", ".part")
            temporary = encryptedTemporary
            val inner = PortableDataZipBundleArchive.export(
                dataRoot, plainZipPath, signingPrivateKey, signingPublicKey, createdAtEpochMillis
            )
            setPrivatePermissions(plainZipPath, directory = false)
            val aad = headerAad(ITERATIONS, salt)
            val key = PortableDataPassphraseKeyDerivation.deriveAes256(passphrase, salt, ITERATIONS)
            var encryptedPayloadBytes = 0L
            DataOutputStream(Files.newOutputStream(
                encryptedTemporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS
            )).use { output ->
                output.write(aad)
                Files.newInputStream(plainZipPath).use { input ->
                    encryptedPayloadBytes = PortableDataBundleCrypto.encrypt(
                        input, output, key, aad, MAX_ARCHIVE_BYTES
                    )
                }
                output.flush()
            }
            FileChannel.open(encryptedTemporary, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { it.force(true) }
            moveAtomically(encryptedTemporary, target)
            return ExportResult(inner.bundleId, inner.files, encryptedPayloadBytes, target)
        } catch (failure: Throwable) {
            temporary?.let { runCatching { Files.deleteIfExists(it) } }
            throw failure
        } finally {
            salt.fill(0)
            try {
                plainZip?.let { Files.deleteIfExists(it) }
            } finally {
                deletePrivateStagingDirectory(stagingDirectory)
            }
        }
    }

    fun import(
        archive: Path,
        store: PortableDataStagingStore,
        trustedPublicKey: PublicKey?,
        passphrase: CharArray,
        options: PortableDataZipBundleArchive.ImportOptions = PortableDataZipBundleArchive.ImportOptions()
    ): PortableDataImportResult {
        if (!Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS) ||
            Files.isSymbolicLink(archive) || passphrase.size !in 12..1024 ||
            runCatching { Files.size(archive) }.getOrDefault(Long.MAX_VALUE) !in 1..MAX_ARCHIVE_BYTES) {
            return PortableDataImportResult.Rejected(PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED)
        }
        if (archive.toAbsolutePath().normalize().parent == null) {
            return PortableDataImportResult.Rejected(PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED)
        }
        val stagingDirectory = try {
            createPrivateStagingDirectory()
        } catch (_: Exception) {
            return PortableDataImportResult.Rejected(PortableDataImportResult.Reason.STAGING_FAILED)
        }
        var plainZip: Path? = null
        val salt = ByteArray(PortableDataPassphraseKeyDerivation.SALT_BYTES)
        return try {
            val decryptedZip = try {
                createPrivateStagingFile(stagingDirectory, ".orion-decrypted-", ".zip.part")
            } catch (_: Exception) {
                return PortableDataImportResult.Rejected(PortableDataImportResult.Reason.STAGING_FAILED)
            }
            plainZip = decryptedZip
            DataInputStream(Files.newInputStream(archive)).use { input ->
                val actualMagic = ByteArray(magic.size)
                input.readFully(actualMagic)
                require(actualMagic.contentEquals(magic)) { "Unsupported encrypted archive format." }
                val iterations = input.readInt()
                val saltLength = input.readInt()
                require(iterations in PortableDataPassphraseKeyDerivation.MIN_ITERATIONS..
                    PortableDataPassphraseKeyDerivation.MAX_ITERATIONS)
                require(saltLength == salt.size)
                input.readFully(salt)
                val aad = headerAad(iterations, salt)
                val key = PortableDataPassphraseKeyDerivation.deriveAes256(passphrase, salt, iterations)
                Files.newOutputStream(decryptedZip, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS).use { output ->
                    PortableDataBundleCrypto.decrypt(
                        input, output, key, aad, MAX_ARCHIVE_BYTES
                    )
                    output.flush()
                }
            }
            PortableDataZipBundleArchive.import(decryptedZip, store, trustedPublicKey, options)
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PortableDataImportResult.Rejected(PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED)
        } finally {
            salt.fill(0)
            try {
                plainZip?.let { Files.deleteIfExists(it) }
            } finally {
                deletePrivateStagingDirectory(stagingDirectory)
            }
        }
    }


    private fun createPrivateStagingDirectory(excludedRoot: Path? = null): Path {
        val configuredTemp = Paths.get(System.getProperty("java.io.tmpdir") ?: error("java.io.tmpdir is unavailable."))
        val tempRoot = configuredTemp.toRealPath()
        require(Files.isDirectory(tempRoot, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(tempRoot))
        require(excludedRoot == null || !tempRoot.startsWith(excludedRoot)) {
            "Private staging root must be outside the DATA source tree."
        }
        val directory = try {
            Files.createTempDirectory(
                tempRoot,
                ".orion-private-stage-",
                PosixFilePermissions.asFileAttribute(
                    setOf(
                        java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
                        java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE
                    )
                )
            )
        } catch (_: UnsupportedOperationException) {
            Files.createTempDirectory(tempRoot, ".orion-private-stage-")
        }
        try {
            setPrivatePermissions(directory, directory = true)
            require(!Files.isSymbolicLink(directory) && Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
            require(excludedRoot == null || !directory.startsWith(excludedRoot))
            return directory
        } catch (failure: Throwable) {
            runCatching { Files.deleteIfExists(directory) }
            throw failure
        }
    }

    private fun createPrivateStagingFile(directory: Path, prefix: String, suffix: String): Path {
        val file = try {
            Files.createTempFile(
                directory,
                prefix,
                suffix,
                PosixFilePermissions.asFileAttribute(
                    setOf(
                        java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE
                    )
                )
            )
        } catch (_: UnsupportedOperationException) {
            Files.createTempFile(directory, prefix, suffix)
        }
        try {
            setPrivatePermissions(file, directory = false)
            require(!Files.isSymbolicLink(file) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            return file
        } catch (failure: Throwable) {
            runCatching { Files.deleteIfExists(file) }
            throw failure
        }
    }

    private fun setPrivatePermissions(path: Path, directory: Boolean) {
        val permissions = if (directory) {
            setOf(
                java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
                java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE
            )
        } else {
            setOf(
                java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                java.nio.file.attribute.PosixFilePermission.OWNER_WRITE
            )
        }
        try {
            Files.setPosixFilePermissions(path, permissions)
            check(Files.getPosixFilePermissions(path) == permissions) {
                "Private staging permissions could not be verified."
            }
        } catch (_: UnsupportedOperationException) {
            val file = path.toFile()
            val secured = file.setReadable(false, false) &&
                file.setWritable(false, false) &&
                (!directory || file.setExecutable(false, false)) &&
                file.setReadable(true, true) &&
                file.setWritable(true, true) &&
                (!directory || file.setExecutable(true, true))
            check(secured) { "Private staging permissions could not be enforced." }
        }
    }

    private fun deletePrivateStagingDirectory(directory: Path) {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return
        require(!Files.isSymbolicLink(directory))
        Files.walk(directory).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun headerAad(iterations: Int, salt: ByteArray): ByteArray =
        ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).use { out ->
                out.write(magic)
                out.writeInt(iterations)
                out.writeInt(salt.size)
                out.write(salt)
            }
        }.toByteArray()

    private fun moveAtomically(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            throw IllegalStateException("Atomic archive publication is unavailable; destination was not replaced.")
        }
    }
}
