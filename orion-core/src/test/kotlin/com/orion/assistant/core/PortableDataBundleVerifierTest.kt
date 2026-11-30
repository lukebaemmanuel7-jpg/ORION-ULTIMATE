package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PortableDataBundleVerifierTest {
    private fun hash(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun manifest(path: String, bytes: ByteArray) = PortableDataBundleManifest(
        bundleId = "c".repeat(32),
        createdAtEpochMillis = 1_800_000_000_000L,
        entries = listOf(PortableDataBundleEntry(path, bytes.size.toLong(), hash(bytes)))
    )

    private fun payload(path: String, bytes: ByteArray) =
        PortableDataArchiveEntry(path) { ByteArrayInputStream(bytes) }

    @Test fun verifiesRealPayloadBytesAndTotals() {
        val bytes = "ORION portable data".toByteArray()
        val result = PortableDataBundleVerifier.verify(
            manifest("memory/profile.txt", bytes),
            listOf(payload("memory/profile.txt", bytes))
        )
        assertEquals(
            PortableDataVerificationResult.Verified("c".repeat(32), 1, bytes.size.toLong()),
            result
        )
    }

    @Test fun rejectsMissingAndUnexpectedEntries() {
        val bytes = byteArrayOf(1, 2, 3)
        val manifest = manifest("memory/a.bin", bytes)
        assertEquals(
            PortableDataVerificationResult.Rejected(
                PortableDataVerificationResult.Reason.MISSING_ENTRY, "memory/a.bin"
            ),
            PortableDataBundleVerifier.verify(manifest, emptyList())
        )
        assertEquals(
            PortableDataVerificationResult.Rejected(
                PortableDataVerificationResult.Reason.UNEXPECTED_ENTRY, "memory/extra.bin"
            ),
            PortableDataBundleVerifier.verify(
                manifest, listOf(payload("memory/extra.bin", bytes))
            )
        )
    }

    @Test fun rejectsDuplicateAndCaseCollidingArchiveEntries() {
        val bytes = byteArrayOf(7)
        val manifest = manifest("memory/a.bin", bytes)
        val duplicate = PortableDataBundleVerifier.verify(
            manifest, listOf(payload("memory/a.bin", bytes), payload("memory/a.bin", bytes))
        )
        assertIs<PortableDataVerificationResult.Rejected>(duplicate)
        assertEquals(
            PortableDataVerificationResult.Reason.DUPLICATE_ENTRY,
            duplicate.reason
        )
    }

    @Test fun rejectsActualSizeLargerOrSmallerThanManifest() {
        val declared = byteArrayOf(1, 2)
        val tooLarge = PortableDataBundleVerifier.verify(
            manifest("memory/a.bin", declared),
            listOf(payload("memory/a.bin", byteArrayOf(1, 2, 3)))
        )
        assertEquals(
            PortableDataVerificationResult.Reason.ENTRY_TOO_LARGE,
            assertIs<PortableDataVerificationResult.Rejected>(tooLarge).reason
        )
        val tooSmall = PortableDataBundleVerifier.verify(
            manifest("memory/a.bin", declared),
            listOf(payload("memory/a.bin", byteArrayOf(1)))
        )
        assertEquals(
            PortableDataVerificationResult.Reason.SIZE_MISMATCH,
            assertIs<PortableDataVerificationResult.Rejected>(tooSmall).reason
        )
    }

    @Test fun rejectsHashMismatchAndUnsafePaths() {
        val bytes = byteArrayOf(1, 2, 3)
        val wrongHash = manifest("memory/a.bin", bytes).copy(
            entries = listOf(PortableDataBundleEntry("memory/a.bin", 3, "0".repeat(64)))
        )
        val mismatch = PortableDataBundleVerifier.verify(
            wrongHash, listOf(payload("memory/a.bin", bytes))
        )
        assertEquals(
            PortableDataVerificationResult.Reason.HASH_MISMATCH,
            assertIs<PortableDataVerificationResult.Rejected>(mismatch).reason
        )
        val unsafe = PortableDataBundleVerifier.verify(
            manifest("../escape.bin", bytes), emptyList()
        )
        assertEquals(
            PortableDataVerificationResult.Reason.INVALID_MANIFEST,
            assertIs<PortableDataVerificationResult.Rejected>(unsafe).reason
        )
    }
}
