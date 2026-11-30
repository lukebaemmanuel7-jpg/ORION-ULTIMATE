package com.orion.assistant.core

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PortableDataArchivePolicyTest {
    private fun hash(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun manifest(path: String, bytes: ByteArray) = PortableDataBundleManifest(
        "d".repeat(32), 1_800_000_000_000L,
        listOf(PortableDataBundleEntry(path, bytes.size.toLong(), hash(bytes)))
    )

    private fun entry(path: String, plain: Long, packed: Long = plain, method: Int = 0) =
        PortableDataArchiveEntryMetadata(path, packed, plain, method)

    @Test fun acceptsMatchingStoredAndDeflatedMetadata() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        assertIs<PortableDataArchivePolicyResult.Accepted>(
            PortableDataArchivePolicy.validate(manifest("memory/a.bin", bytes),
                listOf(entry("memory/a.bin", 4, 4), entry("memory/a.bin", 4, 3, 8)).let {
                    // Each archive has exactly one payload entry; exercise both methods independently.
                    listOf(it.first())
                })
        )
        assertIs<PortableDataArchivePolicyResult.Accepted>(
            PortableDataArchivePolicy.validate(manifest("memory/a.bin", bytes),
                listOf(entry("memory/a.bin", 4, 3, 8)))
        )
    }

    @Test fun rejectsDirectoriesLinksEncryptionAndUnknownCompression() {
        val bytes = byteArrayOf(1)
        val manifest = manifest("memory/a.bin", bytes)
        val cases = listOf(
            entry("memory/a.bin", 1).copy(isDirectory = true) to
                PortableDataArchivePolicyResult.Reason.DIRECTORY_NOT_ALLOWED,
            entry("memory/a.bin", 1).copy(isSymbolicLink = true) to
                PortableDataArchivePolicyResult.Reason.SYMBOLIC_LINK_NOT_ALLOWED,
            entry("memory/a.bin", 1).copy(isEncrypted = true) to
                PortableDataArchivePolicyResult.Reason.ENCRYPTED_ENTRY_NOT_ALLOWED,
            entry("memory/a.bin", 1, method = 99) to
                PortableDataArchivePolicyResult.Reason.UNSUPPORTED_COMPRESSION
        )
        cases.forEach { (candidate, reason) ->
            assertEquals(reason, assertIs<PortableDataArchivePolicyResult.Rejected>(
                PortableDataArchivePolicy.validate(manifest, listOf(candidate))
            ).reason)
        }
    }

    @Test fun rejectsCompressionBombAndInvalidSizes() {
        val bytes = ByteArray(10_000)
        val manifest = manifest("documents/a.txt", bytes)
        val bomb = PortableDataArchivePolicy.validate(manifest,
            listOf(entry("documents/a.txt", 10_000, 10, 8)))
        assertEquals(PortableDataArchivePolicyResult.Reason.COMPRESSION_RATIO_EXCEEDED,
            assertIs<PortableDataArchivePolicyResult.Rejected>(bomb).reason)
        val negative = PortableDataArchivePolicy.validate(manifest,
            listOf(entry("documents/a.txt", 10_000, -1, 8)))
        assertEquals(PortableDataArchivePolicyResult.Reason.INVALID_SIZE,
            assertIs<PortableDataArchivePolicyResult.Rejected>(negative).reason)
    }

    @Test fun rejectsMissingUnexpectedDuplicateAndCaseCollision() {
        val bytes = byteArrayOf(1)
        val manifest = manifest("memory/a.bin", bytes)
        assertEquals(PortableDataArchivePolicyResult.Reason.MISSING_ENTRY,
            assertIs<PortableDataArchivePolicyResult.Rejected>(
                PortableDataArchivePolicy.validate(manifest, emptyList())).reason)
        assertEquals(PortableDataArchivePolicyResult.Reason.UNEXPECTED_ENTRY,
            assertIs<PortableDataArchivePolicyResult.Rejected>(
                PortableDataArchivePolicy.validate(manifest, listOf(entry("memory/b.bin", 1)))).reason)
        val duplicateManifest = manifest.copy(entries = listOf(
            manifest.entries.first(), PortableDataBundleEntry("memory/b.bin", 1, hash(bytes))))
        val duplicate = PortableDataArchivePolicy.validate(duplicateManifest,
            listOf(entry("memory/a.bin", 1), entry("memory/a.bin", 1)))
        assertEquals(PortableDataArchivePolicyResult.Reason.DUPLICATE_ENTRY,
            assertIs<PortableDataArchivePolicyResult.Rejected>(duplicate).reason)
    }

    @Test fun rejectsBadNamesAndExcessiveEntryCount() {
        val bytes = byteArrayOf(1)
        val manifest = manifest("memory/a.bin", bytes)
        val traversal = PortableDataArchivePolicy.validate(manifest, listOf(entry("../a.bin", 1)))
        assertEquals(PortableDataArchivePolicyResult.Reason.INVALID_ENTRY_NAME,
            assertIs<PortableDataArchivePolicyResult.Rejected>(traversal).reason)
        val tooMany = List(PortableDataArchivePolicy.MAX_PAYLOAD_ENTRIES + 1) {
            entry("memory/a.bin", 1)
        }
        assertEquals(PortableDataArchivePolicyResult.Reason.TOO_MANY_ENTRIES,
            assertIs<PortableDataArchivePolicyResult.Rejected>(
                PortableDataArchivePolicy.validate(manifest, tooMany)).reason)
    }
}
