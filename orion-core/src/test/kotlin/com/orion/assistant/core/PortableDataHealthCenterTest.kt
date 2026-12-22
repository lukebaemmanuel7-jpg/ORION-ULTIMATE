package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class PortableDataHealthCenterTest {
    @Test fun reportsHealthyTreeButNotesMissingTrustedIndex() {
        val root = Files.createTempDirectory("orion-health")
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/note.txt"), byteArrayOf(1, 2, 3))
        val report = PortableDataHealthCenter().inspect(root, generatedAtMillis = 10)
        assertEquals(PortableDataHealthLevel.HEALTHY, report.level)
        assertTrue(report.isHealthy)
        assertTrue(report.recommendations.any { it.contains("index de confiance") })
        assertEquals(1, report.filesScanned)
    }

    @Test fun classifiesMissingDataRootAsCritical() {
        val root = Files.createTempDirectory("orion-health")
        val report = PortableDataHealthCenter().inspect(root, generatedAtMillis = 20)
        assertEquals(PortableDataHealthLevel.CRITICAL, report.level)
        assertFalse(report.isHealthy)
        assertTrue(report.findingCount > 0)
    }

    @Test fun groupsFindingsByStableCode() {
        val root = Files.createTempDirectory("orion-health")
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/a.txt"), byteArrayOf(1))
        val expected = mapOf(
            "data/memory/a.txt" to PortableDataExpectedFile(1, "0".repeat(64)),
            "data/memory/missing.txt" to PortableDataExpectedFile(1, "0".repeat(64))
        )
        val report = PortableDataHealthCenter().inspect(root, expected, 30)
        assertEquals(PortableDataHealthLevel.CRITICAL, report.level)
        assertTrue(report.categories.any { it.name == PortableDataIntegrityCode.SHA256_MISMATCH.name })
        assertTrue(report.categories.any { it.name == PortableDataIntegrityCode.EXPECTED_FILE_MISSING.name })
    }

    @Test fun rejectsNegativeReportTimestamp() {
        val root = Files.createTempDirectory("orion-health")
        try {
            PortableDataHealthCenter().inspect(root, generatedAtMillis = -1)
            throw AssertionError("negative timestamp should be rejected")
        } catch (_: IllegalArgumentException) { }
    }
}
