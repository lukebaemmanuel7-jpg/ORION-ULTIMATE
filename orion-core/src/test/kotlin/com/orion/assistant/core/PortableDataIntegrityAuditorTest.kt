package com.orion.assistant.core

import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableDataIntegrityAuditorTest {
    private fun sha(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test fun trustedExpectedIndexProducesCleanReadOnlyAudit() {
        val root = Files.createTempDirectory("orion-integrity-clean-")
        val bytes = "known-good".toByteArray()
        Files.createDirectories(root.resolve("data/memory"))
        val file = root.resolve("data/memory/profile.txt")
        Files.write(file, bytes)
        val before = Files.getLastModifiedTime(file)

        val report = PortableDataIntegrityAuditor().audit(
            root,
            mapOf("data/memory/profile.txt" to PortableDataExpectedFile(bytes.size.toLong(), sha(bytes)))
        )

        assertTrue(report.isClean)
        assertEquals(1, report.filesScanned)
        assertEquals(bytes.size.toLong(), report.bytesScanned)
        assertEquals(before, Files.getLastModifiedTime(file))
    }

    @Test fun trustedIndexDetectsSizeAndDigestMismatch() {
        val root = Files.createTempDirectory("orion-integrity-mismatch-")
        Files.createDirectories(root.resolve("data/knowledge"))
        Files.write(root.resolve("data/knowledge/fact.txt"), "changed".toByteArray())

        val report = PortableDataIntegrityAuditor().audit(
            root,
            mapOf("data/knowledge/fact.txt" to PortableDataExpectedFile(3, sha("old".toByteArray())))
        )

        assertFalse(report.isClean)
        assertTrue(report.findings.any { it.code == PortableDataIntegrityCode.SIZE_MISMATCH })
        assertTrue(report.findings.any { it.code == PortableDataIntegrityCode.SHA256_MISMATCH })
    }

    @Test fun unknownAreaIsReportedWithoutFollowingOrDeletingAnything() {
        val root = Files.createTempDirectory("orion-integrity-invalid-")
        Files.createDirectories(root.resolve("data/unknown"))
        val file = root.resolve("data/unknown/keep.txt")
        Files.write(file, byteArrayOf(9))

        val report = PortableDataIntegrityAuditor().audit(root)

        assertTrue(report.findings.any { it.code == PortableDataIntegrityCode.INVALID_RELATIVE_PATH })
        assertTrue(Files.exists(file))
        assertEquals(byteArrayOf(9).toList(), Files.readAllBytes(file).toList())
    }

    @Test fun symbolicLinkIsReportedAndTargetIsUntouched() {
        val root = Files.createTempDirectory("orion-integrity-link-")
        val outside = Files.createTempDirectory("orion-integrity-outside-")
        val sentinel = outside.resolve("sentinel.txt")
        Files.write(sentinel, byteArrayOf(77))
        Files.createDirectories(root.resolve("data/memory"))
        try {
            Files.createSymbolicLink(root.resolve("data/memory/external"), outside)
        } catch (_: Exception) {
            return
        }

        val report = PortableDataIntegrityAuditor().audit(root)

        assertTrue(report.findings.any { it.code == PortableDataIntegrityCode.SYMBOLIC_LINK_REJECTED })
        assertEquals(byteArrayOf(77).toList(), Files.readAllBytes(sentinel).toList())
    }


    @Test fun trustedIndexReportsMissingAndUnexpectedFiles() {
        val root = Files.createTempDirectory("orion-integrity-index-drift-")
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/unexpected.txt"), byteArrayOf(1))
        val report = PortableDataIntegrityAuditor().audit(
            root,
            mapOf("data/memory/missing.txt" to PortableDataExpectedFile(0, sha(byteArrayOf())))
        )

        assertTrue(report.findings.any { it.code == PortableDataIntegrityCode.UNEXPECTED_FILE })
        assertTrue(report.findings.any { it.code == PortableDataIntegrityCode.EXPECTED_FILE_MISSING })
    }

}
