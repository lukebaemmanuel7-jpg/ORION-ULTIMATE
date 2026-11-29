package com.orion.assistant.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.PrivateKey
import java.security.PublicKey
import java.util.UUID

/**
 * Android Storage Access Framework bridge for portable data ZIPs.
 *
 * SAF URIs are treated as streams, never as filesystem paths. Import first copies
 * the selected document into a bounded private cache file because the JVM ZIP
 * reader needs random access to the central directory. The cache copy is deleted
 * on every exit path. Export creates and verifies a private ZIP before streaming
 * it to the user-selected document URI.
 *
 * A DocumentProvider may not support atomic replacement. Therefore an interrupted
 * SAF export can leave a partial destination document; the source data/ tree is
 * never modified. Import publication remains protected by the core transaction.
 */
class PortableDataSafBundleAccess(private val context: Context) {
    data class SafExportResult(val bundleId: String, val files: Int, val bytes: Long)

    companion object {
        const val MAX_ARCHIVE_BYTES = PortableDataPathPolicy.MAX_BUNDLE_BYTES + 10L * 1024L * 1024L

        fun createDocumentIntent(fileName: String = "ORION-data.orionzip"): Intent =
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
                putExtra(Intent.EXTRA_TITLE, fileName)
            }

        fun openDocumentIntent(): Intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
            }
    }

    /** Export using the active non-exportable Android Keystore signing identity. */
    fun exportToDocument(dataRoot: Path, destination: Uri, keyManager: AndroidPortableDataKeyManager): SafExportResult {
        val signing = keyManager.getOrCreateSigningKey()
        return exportToDocument(dataRoot, destination, signing.privateKey, signing.publicKey)
    }

    /**
     * Export a signed and passphrase-encrypted archive for migration to another device.
     * The passphrase is supplied by the UI and is never stored by this bridge.
     */
    fun exportEncryptedToDocument(
        dataRoot: Path,
        destination: Uri,
        keyManager: AndroidPortableDataKeyManager,
        passphrase: CharArray
    ): SafExportResult {
        val signing = keyManager.getOrCreateSigningKey()
        val cache = createPrivateTemp("orion-encrypted-export")
        try {
            val result = PortableDataEncryptedZipBundleArchive.export(
                dataRoot, cache.toPath(), signing.privateKey, signing.publicKey, passphrase
            )
            val output = context.contentResolver.openOutputStream(destination, "w")
                ?: throw IllegalStateException("Impossible d'ouvrir le document SAF en écriture.")
            output.use { target ->
                FileInputStream(cache).use { source -> source.copyBoundedTo(target, MAX_ARCHIVE_BYTES) }
                target.flush()
            }
            return SafExportResult(result.bundleId, result.files, result.encryptedBytes)
        } finally {
            cache.delete()
        }
    }

    /** Cross-device encrypted import using a peer Ed25519 key pinned out-of-band. */
    fun importEncryptedFromDocument(
        source: Uri,
        keyManager: AndroidPortableDataKeyManager,
        trustedSigningKeyId: String,
        passphrase: CharArray,
        options: PortableDataZipBundleArchive.ImportOptions = PortableDataZipBundleArchive.ImportOptions()
    ): PortableDataImportResult {
        val trusted = keyManager.getPinnedTrustedSigningPublicKey(trustedSigningKeyId)
            ?: return PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.SIGNATURE_REQUIRED_OR_UNTRUSTED
            )
        val cache = createPrivateTemp("orion-encrypted-peer-import")
        return try {
            val input = context.contentResolver.openInputStream(source)
                ?: return PortableDataImportResult.Rejected(
                    PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
                )
            input.use { stream ->
                FileOutputStream(cache, false).use { output ->
                    stream.copyBoundedTo(output, MAX_ARCHIVE_BYTES)
                    output.fd.sync()
                }
            }
            PortableDataEncryptedZipBundleArchive.import(
                cache.toPath(), PortableDataFileSystemStore(context.filesDir.toPath()),
                trusted, passphrase, options
            )
        } catch (_: SecurityException) {
            PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
            )
        } finally {
            cache.delete()
        }
    }

    /** Import a passphrase-encrypted archive, trusting only a locally pinned signing key version. */
    fun importEncryptedFromDocument(
        source: Uri,
        keyManager: AndroidPortableDataKeyManager,
        trustedSigningKeyVersion: Int,
        passphrase: CharArray,
        options: PortableDataZipBundleArchive.ImportOptions = PortableDataZipBundleArchive.ImportOptions()
    ): PortableDataImportResult {
        val trusted = keyManager.getSigningPublicKey(trustedSigningKeyVersion)
            ?: return PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.SIGNATURE_REQUIRED_OR_UNTRUSTED
            )
        val cache = createPrivateTemp("orion-encrypted-import")
        return try {
            val input = context.contentResolver.openInputStream(source)
                ?: return PortableDataImportResult.Rejected(
                    PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
                )
            input.use { stream ->
                FileOutputStream(cache, false).use { output ->
                    stream.copyBoundedTo(output, MAX_ARCHIVE_BYTES)
                    output.fd.sync()
                }
            }
            PortableDataEncryptedZipBundleArchive.import(
                cache.toPath(),
                PortableDataFileSystemStore(context.filesDir.toPath()),
                trusted,
                passphrase,
                options
            )
        } catch (_: SecurityException) {
            PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
            )
        } finally {
            cache.delete()
        }
    }

    /** Import using a locally pinned signing key version; never trust a key from the archive. */
    fun importFromDocument(
        source: Uri,
        keyManager: AndroidPortableDataKeyManager,
        trustedSigningKeyVersion: Int,
        options: PortableDataZipBundleArchive.ImportOptions = PortableDataZipBundleArchive.ImportOptions()
    ): PortableDataImportResult {
        val trusted = keyManager.getSigningPublicKey(trustedSigningKeyVersion)
            ?: return PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.SIGNATURE_REQUIRED_OR_UNTRUSTED
            )
        return importFromDocument(source, trusted, options)
    }

    /** Import signed by a peer key pinned through the independent trust-confirmation flow. */
    fun importFromDocument(
        source: Uri,
        keyManager: AndroidPortableDataKeyManager,
        trustedSigningKeyId: String,
        options: PortableDataZipBundleArchive.ImportOptions = PortableDataZipBundleArchive.ImportOptions()
    ): PortableDataImportResult {
        val trusted = keyManager.getPinnedTrustedSigningPublicKey(trustedSigningKeyId)
            ?: return PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.SIGNATURE_REQUIRED_OR_UNTRUSTED
            )
        return importFromDocument(source, trusted, options)
    }

    fun exportToDocument(
        dataRoot: Path,
        destination: Uri,
        privateKey: PrivateKey,
        publicKey: PublicKey
    ): SafExportResult {
        val cache = createPrivateTemp("orion-export")
        try {
            val result = PortableDataZipBundleArchive.export(dataRoot, cache.toPath(), privateKey, publicKey)
            val output = context.contentResolver.openOutputStream(destination, "w")
                ?: throw IllegalStateException("Impossible d'ouvrir le document SAF en écriture.")
            output.use { target ->
                FileInputStream(cache).use { source -> source.copyBoundedTo(target, MAX_ARCHIVE_BYTES) }
                target.flush()
            }
            return SafExportResult(result.bundleId, result.files, result.bytes)
        } finally {
            cache.delete()
        }
    }

    fun importFromDocument(
        source: Uri,
        trustedPublicKey: PublicKey?,
        options: PortableDataZipBundleArchive.ImportOptions = PortableDataZipBundleArchive.ImportOptions()
    ): PortableDataImportResult {
        val cache = createPrivateTemp("orion-import")
        return try {
            val input = context.contentResolver.openInputStream(source)
                ?: return PortableDataImportResult.Rejected(
                    PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
                )
            input.use { stream ->
                FileOutputStream(cache, false).use { output ->
                    stream.copyBoundedTo(output, MAX_ARCHIVE_BYTES)
                    output.fd.sync()
                }
            }
            PortableDataZipBundleArchive.import(
                cache.toPath(),
                PortableDataFileSystemStore(context.filesDir.toPath()),
                trustedPublicKey,
                options
            )
        } catch (_: SecurityException) {
            PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
            )
        } finally {
            cache.delete()
        }
    }

    private fun createPrivateTemp(prefix: String): File {
        val directory = File(context.cacheDir, "orion-portable-transfer")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Impossible de créer le cache privé ORION.")
        }
        require(directory.isDirectory && !Files.isSymbolicLink(directory.toPath()))
        return File.createTempFile("$prefix-${UUID.randomUUID()}-", ".zip.part", directory)
    }

    private fun java.io.InputStream.copyBoundedTo(
        output: java.io.OutputStream,
        maximumBytes: Long
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            var read = read(buffer)
            if (read < 0) break
            if (read == 0) {
                // SAF providers are external stream implementations. Force progress
                // rather than allowing a broken provider to spin the import worker.
                val single = read()
                if (single < 0) break
                buffer[0] = single.toByte()
                read = 1
            }
            require(total <= maximumBytes - read.toLong()) {
                "L'archive dépasse le quota de transfert."
            }
            output.write(buffer, 0, read)
            total += read
        }
        return total
    }
}
