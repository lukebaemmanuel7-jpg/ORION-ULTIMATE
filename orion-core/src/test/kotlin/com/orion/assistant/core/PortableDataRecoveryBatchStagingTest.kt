package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableDataRecoveryBatchStagingTest {
    private val shaA = "039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81"
    private val shaB = "787c798e39a5bc1910355bae6d0cd87a36b2e10fd0202a83e3bb6b005da83472"
    private val bytesA = byteArrayOf(1, 2, 3)
    private val bytesB = byteArrayOf(4, 5, 6)

    @Test fun preparesAllFilesDeterministicallyAndCloseCleansEverySession() {
        val root = Files.createTempDirectory("orion-batch-recovery")
        val targetA = "data/memory/a.bin"
        val targetB = "data/knowledge/b.bin"
        val expected = mapOf(
            targetA to PortableDataExpectedFile(3, shaA),
            targetB to PortableDataExpectedFile(3, shaB)
        )
        val candidates = listOf(
            PortableDataRecoveryCandidate(targetB, "b", 3, shaB, PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP),
            PortableDataRecoveryCandidate(targetA, "a", 3, shaA, PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP)
        )
        val plans = listOf(
            PortableDataRecoveryPlan(targetB, PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY,
                "b", 3, shaB, "MATCH"),
            PortableDataRecoveryPlan(targetA, PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY,
                "a", 3, shaA, "MATCH")
        )
        val batch = PortableDataRecoveryBatchStaging(root.resolve("staging")).prepare(
            plans, candidates, expected
        ) { id -> ByteArrayInputStream(if (id == "a") bytesA else bytesB) }

        assertEquals(6L, batch.totalBytes)
        assertEquals(listOf(targetB, targetA), batch.stagedFiles.map { it.targetPath })
        assertTrue(batch.stagedFiles.all { Files.exists(it.stagedPath) })
        batch.close()
        assertTrue(batch.stagedFiles.all { !Files.exists(it.stagedPath) })
        Files.list(root.resolve("staging")).use { assertEquals(0L, it.count()) }
    }

    @Test fun anySourceFailureDiscardsEarlierStagedFiles() {
        val root = Files.createTempDirectory("orion-batch-failure")
        val a = "data/memory/a.bin"
        val b = "data/memory/b.bin"
        val expected = mapOf(a to PortableDataExpectedFile(3, shaA), b to PortableDataExpectedFile(3, shaB))
        val candidates = listOf(
            PortableDataRecoveryCandidate(a, "a", 3, shaA, PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP),
            PortableDataRecoveryCandidate(b, "b", 3, shaB, PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP)
        )
        val plans = listOf(
            PortableDataRecoveryPlan(a, PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY, "a", 3, shaA, "MATCH"),
            PortableDataRecoveryPlan(b, PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY, "b", 3, shaB, "MATCH")
        )
        assertFailsWith<IllegalArgumentException> {
            PortableDataRecoveryBatchStaging(root.resolve("staging")).prepare(
                plans, candidates, expected
            ) { id -> ByteArrayInputStream(if (id == "a") bytesA else byteArrayOf(0, 0, 0)) }
        }
        Files.list(root.resolve("staging")).use { assertEquals(0L, it.count()) }
    }

    @Test fun refusesUnresolvedPlanBeforeCreatingStaging() {
        val root = Files.createTempDirectory("orion-batch-unresolved")
        val target = "data/memory/a.bin"
        assertFailsWith<IllegalArgumentException> {
            PortableDataRecoveryBatchStaging(root.resolve("staging")).prepare(
                listOf(PortableDataRecoveryPlan(
                    target, PortableDataRecoveryDecision.MANUAL_REVIEW_REQUIRED,
                    reasonCode = "REVIEW"
                )), emptyList(), emptyMap()
            ) { ByteArrayInputStream(bytesA) }
        }
        assertFalse(Files.exists(root.resolve("staging")))
    }
}
