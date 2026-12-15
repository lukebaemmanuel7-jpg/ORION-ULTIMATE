package com.orion.assistant.core

import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import javax.crypto.KeyGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EncryptedFileOrionPersistedAgentTaskStoreTest {
    private fun key() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun task(id: String = "task-01", now: Long = 1_800_000_000_000L) =
        OrionPersistedAgentTask(id, "core-01", "core.lead", "Audit CORE", "Inspect existing contracts", now)

    @Test fun survivesRestartAndDoesNotExposePromptInPlaintext() {
        val root = Files.createTempDirectory("orion-agent-store")
        val secret = key()
        val first = EncryptedFileOrionPersistedAgentTaskStore(root, secret, nowEpochMillis = { 1_800_000_000_200L })
        assertTrue(first.enqueue(task()))
        val raw = Files.readAllBytes(root.resolve("agent-tasks.enc"))
        assertFalse(raw.toString(Charsets.ISO_8859_1).contains("Inspect existing contracts"))

        val second = EncryptedFileOrionPersistedAgentTaskStore(root, secret, nowEpochMillis = { 1_800_000_000_200L })
        val claimed = assertNotNull(second.claimNext(1_800_000_000_100L))
        assertEquals(OrionPersistedAgentTaskStatus.RUNNING, claimed.status)
        assertTrue(second.complete(claimed.id, "Audit completed"))
        val afterRestart = EncryptedFileOrionPersistedAgentTaskStore(root, secret, nowEpochMillis = { 1_800_000_000_200L })
        assertEquals(OrionPersistedAgentTaskStatus.COMPLETED, afterRestart.snapshot().single().status)
        assertEquals("Audit completed", afterRestart.snapshot().single().output)
    }

    @Test fun rejectsWrongKeyAndTamperedCiphertext() {
        val root = Files.createTempDirectory("orion-agent-tamper")
        val store = EncryptedFileOrionPersistedAgentTaskStore(root, key())
        assertTrue(store.enqueue(task()))
        val bytes = Files.readAllBytes(root.resolve("agent-tasks.enc"))
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
        Files.write(root.resolve("agent-tasks.enc"), bytes)
        val reopened = EncryptedFileOrionPersistedAgentTaskStore(root, key())
        assertTrue(runCatching { reopened.snapshot() }.isFailure)
    }

    @Test fun recoversStaleRunningTaskAndBoundsAttempts() {
        val root = Files.createTempDirectory("orion-agent-recovery")
        val store = EncryptedFileOrionPersistedAgentTaskStore(root, key(), staleRunningAfterMillis = 1_000L, maxAttempts = 2)
        assertTrue(store.enqueue(task()))
        assertEquals(1, store.claimNext(1_800_000_000_100L)?.attempt)
        assertEquals(2, store.claimNext(1_800_000_001_200L)?.attempt)
        assertNull(store.claimNext(1_800_000_002_300L))
        assertEquals(OrionPersistedAgentTaskStatus.FAILED, store.snapshot().single().status)
        assertEquals("agent_execution_interrupted", store.snapshot().single().errorCode)
    }

    @Test fun twoStoreInstancesCannotClaimTheSameTask() {
        val root = Files.createTempDirectory("orion-agent-concurrency")
        val secret = key()
        val first = EncryptedFileOrionPersistedAgentTaskStore(root, secret)
        val second = EncryptedFileOrionPersistedAgentTaskStore(root, secret)
        assertTrue(first.enqueue(task()))
        val gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val a = pool.submit<OrionPersistedAgentTask?> { gate.await(); first.claimNext(1_800_000_000_100L) }
            val b = pool.submit<OrionPersistedAgentTask?> { gate.await(); second.claimNext(1_800_000_000_100L) }
            gate.countDown()
            val claims = listOf(a.get(), b.get()).count { it != null }
            assertEquals(1, claims)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun refusesCompletionForTaskThatWasNotClaimed() {
        val root = Files.createTempDirectory("orion-agent-state")
        val store = EncryptedFileOrionPersistedAgentTaskStore(root, key())
        assertTrue(store.enqueue(task()))
        assertFalse(store.complete("task-01", "not claimed"))
        assertTrue(store.fail("task-01", "invalid_state", blocked = true).not())
        assertEquals(OrionPersistedAgentTaskStatus.QUEUED, store.snapshot().single().status)
    }
}
