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
    private const val MAX_ARCHIVE_BYTES = PortableDataPathPolicy.MAX_BUNDLE_BYTES + 8L * 1024L * 1024L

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
        val plainZip = Files.createTempFile(realParent, ".orion-plain-", ".zip.part")
        val temporary = realParent.resolve(".${safeTarget.fileName}.${java.util.UUID.randomUUID()}.part")
        val salt = ByteArray(PortableDataPassphraseKeyDerivation.SALT_BYTES).also(SecureRandom()::nextBytes)
        try {
            val inner = PortableDataZipBundleArchive.export(
                dataRoot, plainZip, signingPrivateKey, signingPublicKey, createdAtEpochMillis
            )
            val aad = headerAad(ITERATIONS, salt)
            val key = PortableDataPassphraseKeyDerivation.deriveAes256(passphrase, salt, ITERATIONS)
            var encryptedPayloadBytes = 0L
            DataOutputStream(Files.newOutputStream(
                temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
            )).use { output ->
                output.write(aad)
                Files.newInputStream(plainZip).use { input ->
                    encryptedPayloadBytes = PortableDataBundleCrypto.encrypt(
                        input, output, key, aad, MAX_ARCHIVE_BYTES
                    )
                }
                output.flush()
            }
            FileChannel.open(temporary, StandardOpenOption.WRITE).use { it.force(true) }
            moveAtomically(temporary, target)
            return ExportResult(inner.bundleId, inner.files, encryptedPayloadBytes, target)
        } catch (failure: Throwable) {
            runCatching { Files.deleteIfExists(temporary) }
            throw failure
        } finally {
            salt.fill(0)
            Files.deleteIfExists(plainZip)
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
        val plainZip = Files.createTempFile(".orion-decrypted-", ".zip.part")
        val salt = ByteArray(PortableDataPassphraseKeyDerivation.SALT_BYTES)
        return try {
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
                Files.newOutputStream(plainZip, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { output ->
                    PortableDataBundleCrypto.decrypt(
                        input, output, key, aad, MAX_ARCHIVE_BYTES
                    )
                    output.flush()
                }
            }
            PortableDataZipBundleArchive.import(plainZip, store, trustedPublicKey, options)
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PortableDataImportResult.Rejected(PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED)
        } finally {
            salt.fill(0)
            runCatching { Files.deleteIfExists(plainZip) }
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
