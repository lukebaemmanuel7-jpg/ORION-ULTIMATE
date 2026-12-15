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

class EncryptedFileOrionAgentTaskStoreTest {
    private fun key() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun task(id: String = "task-01", now: Long = 1_800_000_000_000L) =
        OrionPersistedAgentTask(id, "core-01", "core.lead", "Audit CORE", "Inspect existing contracts", now)

    @Test fun survivesRestartAndDoesNotExposePromptInPlaintext() {
        val root = Files.createTempDirectory("orion-agent-store")
        val secret = key()
        val first = EncryptedFileOrionAgentTaskStore(root, secret, nowEpochMillis = { 1_800_000_000_200L })
        assertTrue(first.enqueue(task()))
        val raw = Files.readAllBytes(root.resolve("agent-tasks.enc"))
        assertFalse(raw.toString(Charsets.ISO_8859_1).contains("Inspect existing contracts"))

        val second = EncryptedFileOrionAgentTaskStore(root, secret, nowEpochMillis = { 1_800_000_000_200L })
        val claimed = assertNotNull(second.claimNext(1_800_000_000_100L))
        assertEquals(OrionAgentTaskStatus.RUNNING, claimed.status)
        assertTrue(second.complete(claimed.id, "Audit completed"))
        val afterRestart = EncryptedFileOrionAgentTaskStore(root, secret, nowEpochMillis = { 1_800_000_000_200L })
        assertEquals(OrionAgentTaskStatus.COMPLETED, afterRestart.snapshot().single().status)
        assertEquals("Audit completed", afterRestart.snapshot().single().output)
    }

    @Test fun rejectsWrongKeyAndTamperedCiphertext() {
        val root = Files.createTempDirectory("orion-agent-tamper")
        val store = EncryptedFileOrionAgentTaskStore(root, key())
        assertTrue(store.enqueue(task()))
        val bytes = Files.readAllBytes(root.resolve("agent-tasks.enc"))
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
        Files.write(root.resolve("agent-tasks.enc"), bytes)
        val reopened = EncryptedFileOrionAgentTaskStore(root, key())
        assertTrue(runCatching { reopened.snapshot() }.isFailure)
    }

    @Test fun recoversStaleRunningTaskAndBoundsAttempts() {
        val root = Files.createTempDirectory("orion-agent-recovery")
        val store = EncryptedFileOrionAgentTaskStore(root, key(), staleRunningAfterMillis = 1_000L, maxAttempts = 2)
        assertTrue(store.enqueue(task()))
        assertEquals(1, store.claimNext(1_800_000_000_100L)?.attempt)
        assertEquals(2, store.claimNext(1_800_000_001_200L)?.attempt)
        assertNull(store.claimNext(1_800_000_002_300L))
        assertEquals(OrionAgentTaskStatus.FAILED, store.snapshot().single().status)
        assertEquals("agent_execution_interrupted", store.snapshot().single().errorCode)
    }

    @Test fun recordsStaleRecoveryEvenWhenTaskIsImmediatelyReclaimed() {
        val root = Files.createTempDirectory("orion-agent-recovery-history")
        val store = EncryptedFileOrionAgentTaskStore(
            root,
            key(),
            staleRunningAfterMillis = 1_000L,
            maxAttempts = 3
        )
        assertTrue(store.enqueue(task()))
        assertEquals(1, store.claimNext(1_800_000_000_100L)?.attempt)
        val reclaimed = assertNotNull(store.claimNext(1_800_000_001_200L))
        assertEquals(2, reclaimed.attempt)
        assertEquals(
            listOf(
                "task_enqueued",
                "worker_claimed",
                "worker_recovery",
                "worker_reclaimed_after_recovery"
            ),
            reclaimed.transitions.map { it.reasonCode }
        )
        assertEquals(
            listOf(
                OrionAgentTaskStatus.QUEUED,
                OrionAgentTaskStatus.RUNNING,
                OrionAgentTaskStatus.QUEUED,
                OrionAgentTaskStatus.RUNNING
            ),
            reclaimed.transitions.map { it.toStatus }
        )
    }

    @Test fun archivesWholeCompletedMissionTreeAndSurvivesRestart() {
        val root = Files.createTempDirectory("orion-agent-archive")
        val secret = key()
        val store = EncryptedFileOrionAgentTaskStore(
            root,
            secret,
            nowEpochMillis = { 1_800_000_000_400L }
        )
        val parent = task()
        assertTrue(store.enqueue(parent))
        assertNotNull(store.claimNext(1_800_000_000_100L))
        val child = task("task-child", 1_800_000_000_200L).copy(
            agentId = "core.contracts",
            parentTaskId = parent.id
        )
        assertTrue(store.enqueueBatch(listOf(child)))
        assertTrue(store.awaitChildren(parent.id))
        val claimedChild = assertNotNull(store.claimNext(1_800_000_000_300L))
        assertTrue(store.complete(claimedChild.id, "Child completed"))
        assertEquals(OrionAgentTaskStatus.COMPLETED, store.snapshot().single { it.id == parent.id }.status)

        assertEquals(1, store.archiveTerminalMissions(Long.MAX_VALUE, maxMissions = 10))
        assertTrue(store.snapshot().isEmpty())
        val archived = store.archivedSnapshot()
        assertEquals(setOf(parent.id, child.id), archived.map { it.id }.toSet())
        assertEquals(parent.id, archived.single { it.id == child.id }.parentTaskId)
        assertEquals(0, store.archiveTerminalMissions(Long.MAX_VALUE, maxMissions = 10))
        assertEquals(2, store.archivedSnapshot().size)

        val reopened = EncryptedFileOrionAgentTaskStore(root, secret)
        assertTrue(reopened.snapshot().isEmpty())
        assertEquals(setOf(parent.id, child.id), reopened.archivedSnapshot().map { it.id }.toSet())
    }

    @Test fun doesNotArchiveNonTerminalMissions() {
        val root = Files.createTempDirectory("orion-agent-archive-active")
        val store = EncryptedFileOrionAgentTaskStore(root, key())
        assertTrue(store.enqueue(task()))
        assertEquals(0, store.archiveTerminalMissions(Long.MAX_VALUE))
        assertEquals(1, store.snapshot().size)
        assertTrue(store.archivedSnapshot().isEmpty())
    }

    @Test fun twoStoreInstancesCannotClaimTheSameTask() {
        val root = Files.createTempDirectory("orion-agent-concurrency")
        val secret = key()
        val first = EncryptedFileOrionAgentTaskStore(root, secret)
        val second = EncryptedFileOrionAgentTaskStore(root, secret)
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

    @Test fun persistsParentTaskLinksAcrossStoreRecreation() {
        val root = Files.createTempDirectory("orion-agent-hierarchy")
        val secret = key()
        val first = EncryptedFileOrionAgentTaskStore(root, secret)
        assertTrue(first.enqueue(task()))
        val claimed = assertNotNull(first.claimNext(1_800_000_000_100L))
        val child = task("task-child", 1_800_000_000_200L).copy(
            agentId = "core.contracts",
            parentTaskId = claimed.id
        )
        assertTrue(first.enqueueBatch(listOf(child)))
        val reopened = EncryptedFileOrionAgentTaskStore(root, secret)
        assertEquals(claimed.id, reopened.snapshot().single { it.id == child.id }.parentTaskId)
        assertEquals(2, reopened.snapshot().size)
    }

    @Test fun allowsIndependentQaTaskToReferenceCompletedCrossTeamDeliverable() {
        val root = Files.createTempDirectory("orion-agent-qa-link")
        val store = EncryptedFileOrionAgentTaskStore(
            root, key(), nowEpochMillis = { 1_800_000_000_300L }
        )
        assertTrue(store.enqueue(task()))
        val claimed = assertNotNull(store.claimNext(1_800_000_000_100L))
        assertTrue(store.complete(claimed.id, "Specialist report"))
        val qa = OrionPersistedAgentTask(
            id = "qa-review-01", teamId = "qa-01", agentId = "qa.core",
            title = "Independent QA", prompt = OrionAgentDelegationProtocol.wrap("Review report"),
            createdAtEpochMillis = 1_800_000_000_200L, parentTaskId = claimed.id
        )
        assertTrue(store.enqueueBatch(listOf(qa)))
        assertEquals(claimed.id, store.snapshot().single { it.id == qa.id }.parentTaskId)
    }

    @Test fun finalChildCompletionPersistsParentAggregateImmediately() {
        val root = Files.createTempDirectory("orion-agent-parent-success")
        val secret = key()
        val store = EncryptedFileOrionAgentTaskStore(
            root, secret, nowEpochMillis = { 1_800_000_000_500L }
        )
        assertTrue(store.enqueue(task("task-parent")))
        val parent = assertNotNull(store.claimNext(1_800_000_000_100L))
        val children = listOf(
            task("task-child-a", 1_800_000_000_200L).copy(agentId = "core.architecture", parentTaskId = parent.id),
            task("task-child-b", 1_800_000_000_300L).copy(agentId = "core.compatibility", parentTaskId = parent.id)
        )
        assertTrue(store.enqueueBatch(children))
        assertTrue(store.awaitChildren(parent.id))

        val first = assertNotNull(store.claimNext(1_800_000_000_400L))
        assertTrue(store.complete(first.id, "architecture result"))
        assertEquals(OrionAgentTaskStatus.WAITING_CHILDREN,
            store.snapshot().single { it.id == parent.id }.status)

        val second = assertNotNull(store.claimNext(1_800_000_000_450L))
        assertTrue(store.complete(second.id, "compatibility result"))

        // No extra claimNext call: the final child write must durably finish the parent.
        val reopened = EncryptedFileOrionAgentTaskStore(root, secret)
        val completedParent = reopened.snapshot().single { it.id == parent.id }
        assertEquals(OrionAgentTaskStatus.COMPLETED, completedParent.status)
        assertTrue(completedParent.output.orEmpty().contains("architecture result"))
        assertTrue(completedParent.output.orEmpty().contains("compatibility result"))
    }

    @Test fun failedChildImmediatelyFailsPersistedParentMission() {
        val root = Files.createTempDirectory("orion-agent-parent-failure")
        val store = EncryptedFileOrionAgentTaskStore(
            root, key(), nowEpochMillis = { 1_800_000_000_600L }
        )
        assertTrue(store.enqueue(task("task-parent")))
        val parent = assertNotNull(store.claimNext(1_800_000_000_100L))
        val child = task("task-child", 1_800_000_000_200L).copy(
            agentId = "core.architecture", parentTaskId = parent.id
        )
        assertTrue(store.enqueueBatch(listOf(child)))
        assertTrue(store.awaitChildren(parent.id))
        val claimedChild = assertNotNull(store.claimNext(1_800_000_000_300L))
        assertTrue(store.fail(claimedChild.id, "agent_execution_failed", blocked = false))
        val failedParent = store.snapshot().single { it.id == parent.id }
        assertEquals(OrionAgentTaskStatus.FAILED, failedParent.status)
        assertEquals("child_task_failed", failedParent.errorCode)
    }

    @Test fun leafCompletionReconcilesEveryWaitingAncestorInOneTransaction() {
        val root = Files.createTempDirectory("orion-agent-nested-parent")
        val store = EncryptedFileOrionAgentTaskStore(root, key())
        assertTrue(store.enqueue(task("task-root")))
        val rootTask = assertNotNull(store.claimNext(1_800_000_000_100L))

        val middle = task("task-middle", 1_800_000_000_200L).copy(
            agentId = "core.project", parentTaskId = rootTask.id
        )
        assertTrue(store.enqueueBatch(listOf(middle)))
        assertTrue(store.awaitChildren(rootTask.id))
        val middleTask = assertNotNull(store.claimNext(1_800_000_000_300L))

        val leaf = task("task-leaf", 1_800_000_000_400L).copy(
            agentId = "core.specialist", parentTaskId = middleTask.id
        )
        assertTrue(store.enqueueBatch(listOf(leaf)))
        assertTrue(store.awaitChildren(middleTask.id))
        val leafTask = assertNotNull(store.claimNext(1_800_000_000_500L))
        assertTrue(store.complete(leafTask.id, "leaf deliverable"))

        val snapshot = store.snapshot()
        assertEquals(OrionAgentTaskStatus.COMPLETED, snapshot.single { it.id == middleTask.id }.status)
        assertEquals(OrionAgentTaskStatus.COMPLETED, snapshot.single { it.id == rootTask.id }.status)
        assertTrue(snapshot.single { it.id == rootTask.id }.output.orEmpty().contains("leaf deliverable"))
    }

    @Test fun refusesCompletionForTaskThatWasNotClaimed() {
        val root = Files.createTempDirectory("orion-agent-state")
        val store = EncryptedFileOrionAgentTaskStore(root, key())
        assertTrue(store.enqueue(task()))
        assertFalse(store.complete("task-01", "not claimed"))
        assertTrue(store.fail("task-01", "invalid_state", blocked = true).not())
        assertEquals(OrionAgentTaskStatus.QUEUED, store.snapshot().single().status)
    }

    @Test fun qaBlockedSuspendsCompletedDeliverableAndResumeRequiresRevisedPrompt() {
        val root = Files.createTempDirectory("orion-agent-qa-suspension")
        val secret = key()
        val store = EncryptedFileOrionAgentTaskStore(
            root, secret, nowEpochMillis = { 1_800_000_000_500L }
        )
        assertTrue(store.enqueue(task("task-review-target")))
        val claimed = assertNotNull(store.claimNext(1_800_000_000_100L))
        assertTrue(store.complete(claimed.id, "Original deliverable"))

        assertTrue(store.suspendCompleted(claimed.id, "qa_review_blocked"))
        val suspended = store.snapshot().single()
        assertEquals(OrionAgentTaskStatus.SUSPENDED, suspended.status)
        assertEquals("Original deliverable", suspended.output)
        assertEquals("qa_review_blocked", suspended.errorCode)

        val reopened = EncryptedFileOrionAgentTaskStore(
            root, secret, nowEpochMillis = { 1_800_000_000_600L }
        )
        assertFalse(reopened.resumeSuspended(claimed.id, " "))
        assertTrue(reopened.resumeSuspended(claimed.id, "Revise the deliverable using the reviewed findings."))
        val resumed = reopened.snapshot().single()
        assertEquals(OrionAgentTaskStatus.QUEUED, resumed.status)
        assertEquals(0, resumed.attempt)
        assertNull(resumed.output)
        assertNull(resumed.errorCode)
        assertTrue(resumed.prompt.contains("reviewed findings"))
        assertFalse(reopened.resumeSuspended(claimed.id, "Try again"))
    }


    @Test fun suspendedChildFailsWaitingParentAndPreservesChildOutput() {
        val root = Files.createTempDirectory("orion-agent-suspended-child")
        val store = EncryptedFileOrionAgentTaskStore(
            root, key(), nowEpochMillis = { 1_800_000_000_600L }
        )
        assertTrue(store.enqueue(task("task-parent")))
        val parent = assertNotNull(store.claimNext(1_800_000_000_100L))
        val child = task("task-child", 1_800_000_000_200L).copy(
            agentId = "core.architecture", parentTaskId = parent.id
        )
        assertTrue(store.enqueueBatch(listOf(child)))
        assertTrue(store.awaitChildren(parent.id))
        val claimedChild = assertNotNull(store.claimNext(1_800_000_000_300L))
        assertTrue(store.complete(claimedChild.id, "Reviewed child output"))
        assertTrue(store.suspendCompleted(claimedChild.id, "qa_review_blocked"))

        val snapshot = store.snapshot()
        val suspended = snapshot.single { it.id == claimedChild.id }
        assertEquals(OrionAgentTaskStatus.SUSPENDED, suspended.status)
        assertEquals("Reviewed child output", suspended.output)
        assertEquals(OrionAgentTaskStatus.FAILED, snapshot.single { it.id == parent.id }.status)
        assertEquals("child_task_failed", snapshot.single { it.id == parent.id }.errorCode)
    }


    @Test fun resumingSuspendedChildReopensItsFailedWaitingParent() {
        val root = Files.createTempDirectory("orion-agent-resume-parent")
        val store = EncryptedFileOrionAgentTaskStore(
            root, key(), nowEpochMillis = { 1_800_000_000_600L }
        )
        assertTrue(store.enqueue(task("task-parent")))
        val parent = assertNotNull(store.claimNext(1_800_000_000_100L))
        val child = task("task-child", 1_800_000_000_200L).copy(
            agentId = "core.architecture", parentTaskId = parent.id
        )
        assertTrue(store.enqueueBatch(listOf(child)))
        assertTrue(store.awaitChildren(parent.id))
        val claimedChild = assertNotNull(store.claimNext(1_800_000_000_300L))
        assertTrue(store.complete(claimedChild.id, "Initial output"))
        assertTrue(store.suspendCompleted(claimedChild.id, "qa_review_blocked"))
        assertEquals(
            OrionAgentTaskStatus.FAILED,
            store.snapshot().single { it.id == parent.id }.status
        )

        assertTrue(store.resumeSuspended(claimedChild.id, "Apply the QA findings and retry."))
        val snapshot = store.snapshot()
        assertEquals(OrionAgentTaskStatus.QUEUED, snapshot.single { it.id == child.id }.status)
        assertEquals(OrionAgentTaskStatus.WAITING_CHILDREN, snapshot.single { it.id == parent.id }.status)
    }


    @Test fun retriesFailedLeafOnlyWithExplicitRevisedInstructions() {
        val root = Files.createTempDirectory("orion-agent-failed-retry")
        val store = EncryptedFileOrionAgentTaskStore(
            root, key(), nowEpochMillis = { 1_800_000_000_600L }
        )
        assertTrue(store.enqueue(task("task-retry-leaf")))
        val claimed = assertNotNull(store.claimNext(1_800_000_000_100L))
        assertTrue(store.fail(claimed.id, "agent_execution_failed", blocked = false))

        assertFalse(store.retryFailed(claimed.id, " "))
        assertTrue(store.retryFailed(claimed.id, "Use the available evidence and report limitations."))
        val retried = store.snapshot().single()
        assertEquals(OrionAgentTaskStatus.QUEUED, retried.status)
        assertEquals(0, retried.attempt)
        assertNull(retried.errorCode)
        assertTrue(retried.prompt.contains("agent_execution_failed"))
        assertTrue(retried.prompt.contains("available evidence"))
        assertFalse(store.retryFailed(claimed.id, "Try again"))
    }

    @Test fun refusesRetryForBlockedTasksAndFailedParentsWithChildren() {
        val root = Files.createTempDirectory("orion-agent-retry-guards")
        val store = EncryptedFileOrionAgentTaskStore(
            root, key(), nowEpochMillis = { 1_800_000_000_600L }
        )
        assertTrue(store.enqueue(task("task-blocked")))
        val blocked = assertNotNull(store.claimNext(1_800_000_000_100L))
        assertTrue(store.fail(blocked.id, "authorization_denied", blocked = true))
        assertFalse(store.retryFailed(blocked.id, "Retry after bypassing permissions"))

        assertTrue(store.enqueue(task("task-parent", 1_800_000_000_200L)))
        val parent = assertNotNull(store.claimNext(1_800_000_000_300L))
        val child = task("task-child", 1_800_000_000_400L).copy(
            agentId = "core.architecture", parentTaskId = parent.id
        )
        assertTrue(store.enqueueBatch(listOf(child)))
        assertTrue(store.fail(parent.id, "delegation_wait_persistence_failed", blocked = false))
        assertFalse(store.retryFailed(parent.id, "Retry parent without resolving children"))
    }

    @Test fun retryingFailedChildReopensParentMission() {
        val root = Files.createTempDirectory("orion-agent-retry-parent")
        val store = EncryptedFileOrionAgentTaskStore(
            root, key(), nowEpochMillis = { 1_800_000_000_600L }
        )
        assertTrue(store.enqueue(task("task-parent")))
        val parent = assertNotNull(store.claimNext(1_800_000_000_100L))
        val child = task("task-child", 1_800_000_000_200L).copy(
            agentId = "core.architecture", parentTaskId = parent.id
        )
        assertTrue(store.enqueueBatch(listOf(child)))
        assertTrue(store.awaitChildren(parent.id))
        val claimedChild = assertNotNull(store.claimNext(1_800_000_000_300L))
        assertTrue(store.fail(claimedChild.id, "agent_execution_failed", blocked = false))
        assertEquals(
            OrionAgentTaskStatus.FAILED,
            store.snapshot().single { it.id == parent.id }.status
        )

        assertTrue(store.retryFailed(claimedChild.id, "Continue with the required evidence."))
        val snapshot = store.snapshot()
        assertEquals(OrionAgentTaskStatus.QUEUED, snapshot.single { it.id == child.id }.status)
        assertEquals(OrionAgentTaskStatus.WAITING_CHILDREN, snapshot.single { it.id == parent.id }.status)
    }


    @Test fun rechecksAllowlistedBlockedLeafOnlyWithExplicitInstructions() {
        val root = Files.createTempDirectory("orion-agent-blocked-recheck")
        val store = EncryptedFileOrionAgentTaskStore(
            root, key(), nowEpochMillis = { 1_800_000_000_600L }
        )
        assertTrue(store.enqueue(task("task-auth-block")))
        val claimed = assertNotNull(store.claimNext(1_800_000_000_100L))
        assertTrue(store.fail(claimed.id, "authorization_denied", blocked = true))

        assertFalse(store.retryBlocked(claimed.id, " "))
        assertTrue(store.retryBlocked(claimed.id, "I have corrected the required authorization; recheck before proceeding."))
        val queued = store.snapshot().single()
        assertEquals(OrionAgentTaskStatus.QUEUED, queued.status)
        assertEquals(0, queued.attempt)
        assertNull(queued.errorCode)
        assertTrue(queued.prompt.contains("authorization_denied"))
        assertTrue(queued.prompt.contains("recheck before proceeding"))
        assertFalse(store.retryBlocked(claimed.id, "Try again"))
    }

    @Test fun refusesBlockedRecheckForInternalErrorsAndTasksWithChildren() {
        val root = Files.createTempDirectory("orion-agent-blocked-guards")
        val store = EncryptedFileOrionAgentTaskStore(
            root, key(), nowEpochMillis = { 1_800_000_000_600L }
        )
        assertTrue(store.enqueue(task("task-internal-block")))
        val internal = assertNotNull(store.claimNext(1_800_000_000_100L))
        assertTrue(store.fail(internal.id, "invalid_claim_state", blocked = true))
        assertFalse(store.retryBlocked(internal.id, "Retry internal state error"))

        assertTrue(store.enqueue(task("task-parent", 1_800_000_000_200L)))
        val parent = assertNotNull(store.claimNext(1_800_000_000_300L))
        val child = task("task-child", 1_800_000_000_400L).copy(
            agentId = "core.architecture", parentTaskId = parent.id
        )
        assertTrue(store.enqueueBatch(listOf(child)))
        assertTrue(store.fail(parent.id, "authorization_denied", blocked = true))
        assertFalse(store.retryBlocked(parent.id, "Retry blocked parent with children"))
    }


    @Test fun persistsBoundedLifecycleTransitionsAcrossRestartWithoutPromptContent() {
        val root = Files.createTempDirectory("orion-agent-transition-history")
        val secret = key()
        val first = EncryptedFileOrionAgentTaskStore(root, secret, nowEpochMillis = { 1_800_000_000_200L })
        assertTrue(first.enqueue(task()))
        val claimed = assertNotNull(first.claimNext(1_800_000_000_100L))
        assertTrue(first.complete(claimed.id, "Audit completed"))

        val reopened = EncryptedFileOrionAgentTaskStore(root, secret)
        val persisted = reopened.snapshot().single()
        assertEquals(
            listOf(null, OrionAgentTaskStatus.QUEUED, OrionAgentTaskStatus.RUNNING),
            persisted.transitions.map { it.fromStatus }
        )
        assertEquals(
            listOf(OrionAgentTaskStatus.QUEUED, OrionAgentTaskStatus.RUNNING, OrionAgentTaskStatus.COMPLETED),
            persisted.transitions.map { it.toStatus }
        )
        assertTrue(persisted.transitions.all { it.reasonCode.matches(Regex("[a-z][a-z0-9_.-]{1,63}")) })
        assertFalse(persisted.transitions.toString().contains("Inspect existing contracts"))
    }
}
