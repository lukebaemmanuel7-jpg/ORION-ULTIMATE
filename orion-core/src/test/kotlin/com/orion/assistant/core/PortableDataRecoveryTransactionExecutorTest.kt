package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.security.MessageDigest

class PortableDataRecoveryTransactionExecutorTest {
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun plan(path: String, id: String, bytes: ByteArray) = PortableDataRecoveryPlan(path, PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY, id, bytes.size.toLong(), hash(bytes), "TRUSTED")

    @Test fun revalidatesAndPublishesExactPreparedBatch() {
        val root = Files.createTempDirectory("orion-executor"); val bytes = byteArrayOf(1,2,3); val p = root.resolve("payload"); Files.write(p, bytes)
        val f = PortableDataRecoveryStagedFile("data/memory/item.bin", "backup-a", 3, hash(bytes), p, root)
        var received = 0
        val executor = PortableDataRecoveryTransactionExecutor { items -> received = items.size; PortableDataRecoveryPublishResult.Published(items.size) }
        val report = executor.execute(listOf(plan(f.targetPath, f.sourceId, bytes)), PortableDataRecoveryPreparedBatch(listOf(f), 3))
        assertEquals(PortableDataRecoveryExecutionStatus.PUBLISHED, report.status); assertEquals(1, received); assertEquals(3L, report.bytesRevalidated)
    }

    @Test fun rejectsModifiedStagedPayloadBeforePublisher() {
        val root = Files.createTempDirectory("orion-executor"); val expected = byteArrayOf(1,2,3); val p = root.resolve("payload"); Files.write(p, byteArrayOf(9,9,9))
        val f = PortableDataRecoveryStagedFile("data/memory/item.bin", "backup-a", 3, hash(expected), p, root); var called = false
        val executor = PortableDataRecoveryTransactionExecutor { called = true; PortableDataRecoveryPublishResult.Published(1) }
        val report = executor.execute(listOf(plan(f.targetPath, f.sourceId, expected)), PortableDataRecoveryPreparedBatch(listOf(f), 3))
        assertEquals(PortableDataRecoveryExecutionStatus.STAGED_CONTENT_CHANGED, report.status); assertTrue(!called)
    }

    @Test fun refusesUnresolvedPlanWithoutPublishing() {
        var called = false
        val executor = PortableDataRecoveryTransactionExecutor { called = true; PortableDataRecoveryPublishResult.Published(0) }
        val unresolved = PortableDataRecoveryPlan("data/memory/x", PortableDataRecoveryDecision.MANUAL_REVIEW_REQUIRED, reasonCode = "NEEDS_REVIEW")
        val report = executor.execute(listOf(unresolved), PortableDataRecoveryPreparedBatch(emptyList(), 0))
        assertEquals(PortableDataRecoveryExecutionStatus.INVALID_PLAN, report.status); assertTrue(!called)
    }

    @Test fun reportsConcurrentLiveTargetConflict() {
        val root = Files.createTempDirectory("orion-executor"); val bytes = byteArrayOf(4,5); val p = root.resolve("payload"); Files.write(p, bytes)
        val f = PortableDataRecoveryStagedFile("data/memory/x", "backup-b", 2, hash(bytes), p, root)
        val executor = PortableDataRecoveryTransactionExecutor { PortableDataRecoveryPublishResult.Conflict("data/memory/x") }
        val report = executor.execute(listOf(plan(f.targetPath, f.sourceId, bytes)), PortableDataRecoveryPreparedBatch(listOf(f), 2))
        assertEquals(PortableDataRecoveryExecutionStatus.PUBLICATION_CONFLICT, report.status)
    }
}
