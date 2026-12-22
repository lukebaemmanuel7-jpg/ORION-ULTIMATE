package com.orion.assistant.core

import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Verifies the *actual uncompressed bytes* supplied by an archive reader.
 *
 * ZIP parsing and filesystem publication deliberately live outside this class.
 * The caller must expose only regular-file payload streams (never ZIP directory
 * entries), and must not extract paths before this verifier accepts them.
 */
fun interface PortableDataPayload {
    fun openStream(): InputStream
}

data class PortableDataArchiveEntry(
    val path: String,
    val payload: PortableDataPayload
)

sealed interface PortableDataVerificationResult {
    data class Verified(
        val bundleId: String,
        val filesVerified: Int,
        val totalBytesVerified: Long
    ) : PortableDataVerificationResult

    data class Rejected(val reason: Reason, val path: String? = null) :
        PortableDataVerificationResult

    enum class Reason {
        INVALID_MANIFEST, INVALID_PATH, UNEXPECTED_ENTRY, DUPLICATE_ENTRY,
        MISSING_ENTRY, ENTRY_TOO_LARGE, SIZE_MISMATCH, HASH_MISMATCH,
        TOTAL_SIZE_EXCEEDED, READ_FAILURE
    }
}

object PortableDataBundleVerifier {
    private const val BUFFER_SIZE = 32 * 1024

    /**
     * Streams every payload once, enforcing manifest sizes and per-area/global
     * quotas against bytes actually read (not attacker-controlled ZIP metadata).
     * No file is written and no destination path is resolved here.
     */
    fun verify(
        manifest: PortableDataBundleManifest,
        archiveEntries: Iterable<PortableDataArchiveEntry>
    ): PortableDataVerificationResult {
        val encoded = runCatching { PortableDataBundleManifestCodec.encode(manifest) }.getOrNull()
            ?: return PortableDataVerificationResult.Rejected(
                PortableDataVerificationResult.Reason.INVALID_MANIFEST
            )
        if (PortableDataBundleManifestCodec.decode(encoded) == null) {
            return PortableDataVerificationResult.Rejected(
                PortableDataVerificationResult.Reason.INVALID_MANIFEST
            )
        }

        val expected = manifest.entries.associateBy { it.path }
        val seen = HashSet<String>()
        val seenPaths = HashSet<String>()
        var total = 0L
        var count = 0

        for (entry in archiveEntries) {
            val parsed = PortableDataPathPolicy.parse(entry.path)
                ?: return PortableDataVerificationResult.Rejected(
                    PortableDataVerificationResult.Reason.INVALID_PATH, entry.path
                )
            val key = parsed.normalizedPath.lowercase(Locale.ROOT)
            if (!seen.add(key)) return PortableDataVerificationResult.Rejected(
                PortableDataVerificationResult.Reason.DUPLICATE_ENTRY, entry.path
            )
            seenPaths.add(entry.path)
            val declared = expected[entry.path]
                ?: return PortableDataVerificationResult.Rejected(
                    PortableDataVerificationResult.Reason.UNEXPECTED_ENTRY, entry.path
                )
            val digest = MessageDigest.getInstance("SHA-256")
            var actual = 0L
            try {
                entry.payload.openStream().use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        val next = actual + read.toLong()
                        if (next < actual || next > declared.sizeBytes ||
                            next > parsed.area.maxEntryBytes) {
                            return PortableDataVerificationResult.Rejected(
                                PortableDataVerificationResult.Reason.ENTRY_TOO_LARGE, entry.path
                            )
                        }
                        if (total > PortableDataPathPolicy.MAX_BUNDLE_BYTES - read.toLong()) {
                            return PortableDataVerificationResult.Rejected(
                                PortableDataVerificationResult.Reason.TOTAL_SIZE_EXCEEDED, entry.path
                            )
                        }
                        actual = next
                        total += read.toLong()
                        digest.update(buffer, 0, read)
                    }
                }
            } catch (_: Exception) {
                return PortableDataVerificationResult.Rejected(
                    PortableDataVerificationResult.Reason.READ_FAILURE, entry.path
                )
            }
            if (actual != declared.sizeBytes) return PortableDataVerificationResult.Rejected(
                PortableDataVerificationResult.Reason.SIZE_MISMATCH, entry.path
            )
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualHash.equals(declared.sha256, ignoreCase = false)) {
                return PortableDataVerificationResult.Rejected(
                    PortableDataVerificationResult.Reason.HASH_MISMATCH, entry.path
                )
            }
            count++
        }

        if (seen.size != expected.size) {
            val missing = expected.keys.firstOrNull { it !in seenPaths }
            return PortableDataVerificationResult.Rejected(
                PortableDataVerificationResult.Reason.MISSING_ENTRY, missing
            )
        }
        return PortableDataVerificationResult.Verified(manifest.bundleId, count, total)
    }
}
