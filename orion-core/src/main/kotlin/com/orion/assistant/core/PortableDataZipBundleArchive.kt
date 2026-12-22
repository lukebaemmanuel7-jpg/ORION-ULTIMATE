package com.orion.assistant.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Concrete JVM ZIP adapter for complete portable data bundles.
 *
 * Archive layout:
 *   META-INF/orion-manifest.txt
 *   META-INF/orion-signature.txt
 *   <area>/<relative-path> payloads
 *
 * Export is written to a sibling temporary file, every source is hashed before
 * writing and re-hashed while writing, then the finished ZIP is atomically moved.
 * Import never extracts ZIP paths: ZipFile streams are staged by the transaction
 * coordinator and published only after signature, metadata, size and SHA checks.
 *
 * Java's public ZipEntry API does not expose all Unix external attributes. This
 * adapter therefore cannot independently identify every ZIP symlink encoding;
 * it never extracts entries and only writes their bytes as regular files under
 * validated data/ paths. For hostile archives, use a ZIP parser that exposes
 * central-directory external attributes before enabling cross-platform import.
 */
object PortableDataZipBundleArchive {
    const val MANIFEST_ENTRY = "META-INF/orion-manifest.txt"
    const val SIGNATURE_ENTRY = "META-INF/orion-signature.txt"
    private const val BUFFER_BYTES = 64 * 1024

    data class ExportResult(
        val bundleId: String,
        val files: Int,
        val bytes: Long,
        val archive: Path
    )

    data class ImportOptions(
        val conflictPolicy: PortableDataConflictPolicy = PortableDataConflictPolicy.REJECT_EXISTING,
        /** Empty means all entries. Paths are canonical area-relative names, e.g. memory/profile.json. */
        val selectedPaths: Set<String> = emptySet(),
        val allowUnsignedLegacy: Boolean = false
    )

    /**
     * Exports the contents of a data/ directory. The directory must contain only
     * known area directories; symlinks, special files and non-canonical paths fail.
     */
    fun export(
        dataRoot: Path,
        destination: Path,
        signingPrivateKey: PrivateKey,
        signingPublicKey: PublicKey,
        createdAtEpochMillis: Long = System.currentTimeMillis()
    ): ExportResult {
        require(createdAtEpochMillis > 0L)
        require(!Files.isSymbolicLink(dataRoot)) { "The data root must not be a symbolic link." }
        val root = dataRoot.toRealPath()
        require(Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(root))
        val sources = scanSources(root)
        val id = UUID.randomUUID().toString().replace("-", "")
        val manifestEntries = sources.map { source ->
            val (size, hash) = hashFile(source.path, source.maxBytes)
            PortableDataBundleEntry(source.archivePath, size, hash)
        }
        val manifest = PortableDataBundleManifest(id, createdAtEpochMillis, manifestEntries)
        val manifestBytes = PortableDataBundleManifestCodec.encode(manifest)
        val signature = PortableDataBundleSignature.sign(
            manifestBytes, signingPrivateKey, signingPublicKey
        )

        val target = destination.toAbsolutePath().normalize()
        val parent = target.parent ?: throw IllegalArgumentException("Archive destination needs a parent.")
        Files.createDirectories(parent)
        // Resolve the parent after creation: a lexical path outside dataRoot may
        // still point back into it through a symbolic-link directory.
        val realParent = parent.toRealPath()
        require(!realParent.startsWith(root)) {
            "The archive destination must resolve outside the data/ source tree."
        }
        val safeTarget = realParent.resolve(target.fileName)
        require(!Files.exists(safeTarget, LinkOption.NOFOLLOW_LINKS) ||
            !Files.isSymbolicLink(safeTarget))
        val temporary = realParent.resolve(".${safeTarget.fileName}.${UUID.randomUUID()}.part")
        var totalWritten = 0L
        try {
            ZipOutputStream(BufferedOutputStream(Files.newOutputStream(
                temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
            ))).use { zip ->
                // Avoid pathological compression ratios in archives produced by ORION.
                zip.setLevel(Deflater.NO_COMPRESSION)
                writeEntry(zip, MANIFEST_ENTRY, manifestBytes)
                writeEntry(zip, SIGNATURE_ENTRY, signature)
                for (source in sources) {
                    val expected = manifest.entries.first { it.path == source.archivePath }
                    val entry = ZipEntry(source.archivePath).apply { time = 0L }
                    zip.putNextEntry(entry)
                    val digest = MessageDigest.getInstance("SHA-256")
                    var count = 0L
                    Files.newInputStream(source.path).use { input ->
                        val buffer = ByteArray(BUFFER_BYTES)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            if (count > expected.sizeBytes - read.toLong()) {
                                throw IllegalStateException("Source changed or exceeded its manifest size: ${source.archivePath}")
                            }
                            zip.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            count += read
                            totalWritten += read
                        }
                    }
                    zip.closeEntry()
                    val actualHash = digest.digest().toHex()
                    check(count == expected.sizeBytes && actualHash == expected.sha256) {
                        "Source changed during export: ${source.archivePath}"
                    }
                }
            }
            // Re-open and verify the completed archive before publication.
            ZipFile(temporary.toFile()).use { zip ->
                val manifestEntry = zip.getEntry(MANIFEST_ENTRY)
                    ?: error("Exported manifest is missing.")
                val decoded = zip.getInputStream(manifestEntry).use {
                    PortableDataBundleManifestCodec.decode(it.readBounded(
                        PortableDataBundleManifestCodec.MAX_MANIFEST_BYTES.toLong()
                    ))
                } ?: error("Exported manifest is invalid.")
                check(decoded.bundleId == id && decoded.entries.size == sources.size)
            }
            moveAtomically(temporary, target)
            return ExportResult(id, sources.size, totalWritten, target)
        } catch (failure: Throwable) {
            runCatching { Files.deleteIfExists(temporary) }
            throw failure
        }
    }

    /**
     * Imports a ZIP without extracting it. Signature trust is anchored to the
     * caller-supplied public key; a key carried inside the archive is never trusted.
     */
    fun import(
        archive: Path,
        store: PortableDataStagingStore,
        trustedPublicKey: PublicKey?,
        options: ImportOptions = ImportOptions()
    ): PortableDataImportResult {
        if (!Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(archive)) {
            return PortableDataImportResult.Rejected(PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED)
        }
        return try {
            ZipFile(archive.toFile()).use { zip ->
                // Bound enumeration itself; checking size only after toList() would
                // let an archive with millions of empty entries exhaust heap first.
                val maximumArchiveEntries = PortableDataArchivePolicy.MAX_PAYLOAD_ENTRIES + 2
                val all = zip.entries().asSequence().take(maximumArchiveEntries + 1).toList()
                if (all.size > maximumArchiveEntries) {
                    return PortableDataImportResult.Rejected(
                        PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
                    )
                }
                val manifests = all.filter { it.name == MANIFEST_ENTRY }
                val signatures = all.filter { it.name == SIGNATURE_ENTRY }
                if (manifests.size != 1 || signatures.size > 1) {
                    return PortableDataImportResult.Rejected(
                        PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
                    )
                }
                val manifestBytes = zip.getInputStream(manifests.single()).use {
                    it.readBounded(PortableDataBundleManifestCodec.MAX_MANIFEST_BYTES.toLong())
                }
                val originalManifest = PortableDataBundleManifestCodec.decode(manifestBytes)
                    ?: return PortableDataImportResult.Rejected(
                        PortableDataImportResult.Reason.INVALID_MANIFEST
                    )
                if (!PortableDataBundleManifestCodec.encode(originalManifest).contentEquals(manifestBytes)) {
                    return PortableDataImportResult.Rejected(
                        PortableDataImportResult.Reason.INVALID_MANIFEST
                    )
                }
                val signatureBytes = signatures.singleOrNull()?.let { entry ->
                    zip.getInputStream(entry).use {
                        it.readBounded(PortableDataBundleSignature.MAX_SIGNATURE_BYTES.toLong())
                    }
                }
                val signedAndTrusted = signatureBytes != null && trustedPublicKey != null &&
                    PortableDataBundleSignature.verify(manifestBytes, signatureBytes, trustedPublicKey)
                if (!signedAndTrusted && !(signatureBytes == null && trustedPublicKey == null &&
                            options.allowUnsignedLegacy)) {
                    return PortableDataImportResult.Rejected(
                        PortableDataImportResult.Reason.SIGNATURE_REQUIRED_OR_UNTRUSTED
                    )
                }

                val payloadEntries = all.filter { it.name != MANIFEST_ENTRY && it.name != SIGNATURE_ENTRY }
                val metadata = payloadEntries.map { entry ->
                    if (entry.size < 0L || entry.compressedSize < 0L) {
                        return PortableDataImportResult.Rejected(
                            PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED, entry.name
                        )
                    }
                    PortableDataArchiveEntryMetadata(
                        name = entry.name,
                        compressedBytes = entry.compressedSize,
                        uncompressedBytes = entry.size,
                        compressionMethod = entry.method,
                        isDirectory = entry.isDirectory,
                        isSymbolicLink = false, // Not exposed by java.util.zip.ZipEntry.
                        isEncrypted = false // ZipFile rejects unsupported encrypted entries on stream open.
                    )
                }

                // Validate the complete archive before honoring a selective restore.
                // Unselected payloads must still be declared, unique and within quotas.
                when (val fullPolicy = PortableDataArchivePolicy.validate(originalManifest, metadata)) {
                    is PortableDataArchivePolicyResult.Rejected ->
                        return PortableDataImportResult.Rejected(
                            PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED,
                            fullPolicy.entryName
                        )
                    is PortableDataArchivePolicyResult.Accepted -> Unit
                }

                val selected = if (options.selectedPaths.isEmpty()) {
                    originalManifest.entries
                } else {
                    val known = originalManifest.entries.map { it.path }.toSet()
                    if (!known.containsAll(options.selectedPaths)) {
                        return PortableDataImportResult.Rejected(
                            PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
                        )
                    }
                    originalManifest.entries.filter { it.path in options.selectedPaths }
                }
                if (selected.isEmpty() && originalManifest.entries.isNotEmpty()) {
                    return PortableDataImportResult.Rejected(
                        PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
                    )
                }
                val selectedNames = selected.map { it.path }.toSet()
                val selectedZipEntries = payloadEntries.filter { it.name in selectedNames }
                if (selectedZipEntries.size != selected.size) {
                    return PortableDataImportResult.Rejected(
                        PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
                    )
                }
                val subsetManifest = if (selected.size == originalManifest.entries.size) {
                    originalManifest
                } else {
                    originalManifest.copy(entries = selected)
                }
                val subsetMetadata = selectedZipEntries.map { entry ->
                    metadata.first { it.name == entry.name }
                }
                when (val policy = PortableDataArchivePolicy.validate(subsetManifest, subsetMetadata)) {
                    is PortableDataArchivePolicyResult.Rejected ->
                        return PortableDataImportResult.Rejected(
                            PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED,
                            policy.entryName
                        )
                    is PortableDataArchivePolicyResult.Accepted -> Unit
                }
                val importEntries = selectedZipEntries.map { entry ->
                    PortableDataImportEntry(
                        metadata.first { it.name == entry.name }
                    ) { zip.getInputStream(entry) }
                }
                // For selective restore, the original complete manifest was already
                // signature-verified above. The derived subset is trusted in-memory only.
                PortableDataImportCoordinator.import(
                    manifest = subsetManifest,
                    entries = importEntries,
                    store = store,
                    conflictPolicy = options.conflictPolicy,
                    signatureEnvelope = if (selected.size == originalManifest.entries.size) signatureBytes else null,
                    trustedPublicKey = if (selected.size == originalManifest.entries.size) trustedPublicKey else null,
                    allowUnsignedLegacy = selected.size != originalManifest.entries.size ||
                        options.allowUnsignedLegacy
                )
            }
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
            )
        }
    }

    private data class Source(val archivePath: String, val path: Path, val maxBytes: Long)

    private fun scanSources(root: Path): List<Source> {
        val result = ArrayList<Source>()
        Files.walk(root).use { paths ->
            paths.forEach { path ->
                if (path == root) return@forEach
                require(!Files.isSymbolicLink(path)) { "Symbolic links are not exportable." }
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return@forEach
                require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    "Special filesystem entries are not exportable."
                }
                val relative = root.relativize(path).joinToString("/") { it.toString() }
                val parsed = PortableDataPathPolicy.parse(relative)
                    ?: throw IllegalArgumentException("Non-portable data path: $relative")
                require(parsed.normalizedPath.removePrefix("data/") == relative) {
                    "Data path is not canonical."
                }
                result += Source(relative, path, parsed.area.maxEntryBytes)
                require(result.size <= PortableDataBundleManifestCodec.MAX_ENTRIES)
            }
        }
        return result.sortedBy { it.archivePath }
    }

    private fun hashFile(path: Path, maxBytes: Long): Pair<Long, String> {
        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(path))
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                require(count <= maxBytes - read.toLong()) { "File exceeds its area quota." }
                count += read
                digest.update(buffer, 0, read)
            }
        }
        return count to digest.digest().toHex()
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name).apply { time = 0L })
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun moveAtomically(source: Path, destination: Path) {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            throw IllegalStateException("Atomic archive publication is not supported by this filesystem.")
        }
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    private fun java.io.InputStream.readBounded(maxBytes: Long): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = this.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            require(total <= maxBytes - read.toLong()) { "Archive metadata exceeds its quota." }
            output.write(buffer, 0, read)
            total += read
        }
        return output.toByteArray()
    }
}
