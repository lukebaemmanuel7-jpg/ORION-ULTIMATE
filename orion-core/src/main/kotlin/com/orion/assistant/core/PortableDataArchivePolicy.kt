package com.orion.assistant.core

import java.util.Locale

/**
 * Metadata exposed by a ZIP central-directory reader before any payload is opened.
 * Sizes are advisory until PortableDataBundleVerifier checks the actual byte stream.
 */
data class PortableDataArchiveEntryMetadata(
    val name: String,
    val compressedBytes: Long,
    val uncompressedBytes: Long,
    val compressionMethod: Int,
    val isDirectory: Boolean = false,
    val isSymbolicLink: Boolean = false,
    val isEncrypted: Boolean = false
)

sealed interface PortableDataArchivePolicyResult {
    data class Accepted(val payloadEntries: Int, val declaredUncompressedBytes: Long,
                        val declaredCompressedBytes: Long) : PortableDataArchivePolicyResult
    data class Rejected(val reason: Reason, val entryName: String? = null) :
        PortableDataArchivePolicyResult

    enum class Reason {
        TOO_MANY_ENTRIES, INVALID_ENTRY_NAME, DUPLICATE_ENTRY, DIRECTORY_NOT_ALLOWED,
        SYMBOLIC_LINK_NOT_ALLOWED, ENCRYPTED_ENTRY_NOT_ALLOWED, UNSUPPORTED_COMPRESSION,
        INVALID_SIZE, SIZE_MISMATCH, ENTRY_TOO_LARGE, COMPRESSION_RATIO_EXCEEDED,
        TOTAL_UNCOMPRESSED_EXCEEDED, TOTAL_COMPRESSED_EXCEEDED, MISSING_ENTRY,
        UNEXPECTED_ENTRY
    }
}

/**
 * Validates ZIP central-directory metadata before decompression. It is a preflight
 * layer only: metadata can lie, so payload bytes must still pass the streaming verifier.
 */
object PortableDataArchivePolicy {
    const val MAX_PAYLOAD_ENTRIES = PortableDataBundleManifestCodec.MAX_ENTRIES
    const val MAX_COMPRESSION_RATIO = 100L
    const val MAX_COMPRESSED_BUNDLE_BYTES = PortableDataPathPolicy.MAX_BUNDLE_BYTES
    const val MAX_ENTRY_NAME_BYTES = PortableDataPathPolicy.MAX_PATH_LENGTH

    fun validate(
        manifest: PortableDataBundleManifest,
        entries: List<PortableDataArchiveEntryMetadata>
    ): PortableDataArchivePolicyResult {
        val encoded = runCatching { PortableDataBundleManifestCodec.encode(manifest) }.getOrNull()
            ?: return PortableDataArchivePolicyResult.Rejected(
                PortableDataArchivePolicyResult.Reason.UNEXPECTED_ENTRY
            )
        if (PortableDataBundleManifestCodec.decode(encoded) == null) {
            return PortableDataArchivePolicyResult.Rejected(
                PortableDataArchivePolicyResult.Reason.UNEXPECTED_ENTRY
            )
        }
        if (entries.size > MAX_PAYLOAD_ENTRIES) return reject(
            PortableDataArchivePolicyResult.Reason.TOO_MANY_ENTRIES
        )

        val expected = manifest.entries.associateBy { it.path }
        val seen = HashSet<String>()
        var totalCompressed = 0L
        var totalUncompressed = 0L

        for (entry in entries) {
            if (entry.name.toByteArray(Charsets.UTF_8).size > MAX_ENTRY_NAME_BYTES) {
                return reject(PortableDataArchivePolicyResult.Reason.INVALID_ENTRY_NAME, entry.name)
            }
            val parsed = PortableDataPathPolicy.parse(entry.name)
                ?: return reject(PortableDataArchivePolicyResult.Reason.INVALID_ENTRY_NAME, entry.name)
            val key = parsed.normalizedPath.lowercase(Locale.ROOT)
            if (!seen.add(key)) return reject(
                PortableDataArchivePolicyResult.Reason.DUPLICATE_ENTRY, entry.name
            )
            if (entry.isDirectory) return reject(
                PortableDataArchivePolicyResult.Reason.DIRECTORY_NOT_ALLOWED, entry.name
            )
            if (entry.isSymbolicLink) return reject(
                PortableDataArchivePolicyResult.Reason.SYMBOLIC_LINK_NOT_ALLOWED, entry.name
            )
            if (entry.isEncrypted) return reject(
                PortableDataArchivePolicyResult.Reason.ENCRYPTED_ENTRY_NOT_ALLOWED, entry.name
            )
            if (entry.compressionMethod != METHOD_STORED &&
                entry.compressionMethod != METHOD_DEFLATED) {
                return reject(PortableDataArchivePolicyResult.Reason.UNSUPPORTED_COMPRESSION, entry.name)
            }
            if (entry.compressedBytes < 0L || entry.uncompressedBytes < 0L) {
                return reject(PortableDataArchivePolicyResult.Reason.INVALID_SIZE, entry.name)
            }
            val declared = expected[entry.name]
                ?: return reject(PortableDataArchivePolicyResult.Reason.UNEXPECTED_ENTRY, entry.name)
            if (entry.uncompressedBytes != declared.sizeBytes) {
                return reject(PortableDataArchivePolicyResult.Reason.SIZE_MISMATCH, entry.name)
            }
            if (entry.uncompressedBytes > parsed.area.maxEntryBytes) {
                return reject(PortableDataArchivePolicyResult.Reason.ENTRY_TOO_LARGE, entry.name)
            }
            if (entry.uncompressedBytes > 0L) {
                if (entry.compressedBytes == 0L ||
                    entry.uncompressedBytes / entry.compressedBytes > MAX_COMPRESSION_RATIO ||
                    (entry.uncompressedBytes / entry.compressedBytes == MAX_COMPRESSION_RATIO &&
                        entry.uncompressedBytes % entry.compressedBytes != 0L)) {
                    return reject(
                        PortableDataArchivePolicyResult.Reason.COMPRESSION_RATIO_EXCEEDED, entry.name
                    )
                }
            }
            if (totalUncompressed > PortableDataPathPolicy.MAX_BUNDLE_BYTES - entry.uncompressedBytes) {
                return reject(
                    PortableDataArchivePolicyResult.Reason.TOTAL_UNCOMPRESSED_EXCEEDED, entry.name
                )
            }
            if (totalCompressed > MAX_COMPRESSED_BUNDLE_BYTES - entry.compressedBytes) {
                return reject(
                    PortableDataArchivePolicyResult.Reason.TOTAL_COMPRESSED_EXCEEDED, entry.name
                )
            }
            totalUncompressed += entry.uncompressedBytes
            totalCompressed += entry.compressedBytes
        }

        if (seen.size != expected.size) {
            val missing = expected.keys.firstOrNull { it.lowercase(Locale.ROOT) !in seen }
            return reject(PortableDataArchivePolicyResult.Reason.MISSING_ENTRY, missing)
        }
        return PortableDataArchivePolicyResult.Accepted(
            entries.size, totalUncompressed, totalCompressed
        )
    }

    private fun reject(
        reason: PortableDataArchivePolicyResult.Reason,
        name: String? = null
    ) = PortableDataArchivePolicyResult.Rejected(reason, name)

    private const val METHOD_STORED = 0
    private const val METHOD_DEFLATED = 8
}
