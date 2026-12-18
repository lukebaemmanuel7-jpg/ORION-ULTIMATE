package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class OrionAgentOrchestratorTest {
    private open class FakeStore : OrionAgentTaskStore {
        val tasks = linkedMapOf<String, OrionPersistedAgentTask>()
        override fun enqueue(task: OrionPersistedAgentTask): Boolean {
            if (tasks.containsKey(task.id)) return false
            tasks[task.id] = task
            return true
        }
        override fun enqueueBatch(batch: List<OrionPersistedAgentTask>): Boolean {
            if (batch.isEmpty() || batch.size > 3 ||
                batch.any { it.id in tasks } ||
                batch.map { it.id }.distinct().size != batch.size ||
                batch.any { child ->
                    val parent = child.parentTaskId?.let(tasks::get)
                    parent == null || parent.teamId != child.teamId ||
                        parent.status !in setOf(OrionAgentTaskStatus.RUNNING, OrionAgentTaskStatus.COMPLETED)
                }
            ) return false
            batch.forEach { tasks[it.id] = it }
            return true
        }
        override fun awaitChildren(taskId: String): Boolean {
            val parent = tasks[taskId] ?: return false
            if (parent.status != OrionAgentTaskStatus.RUNNING ||
                tasks.values.none { it.parentTaskId == taskId }
            ) return false
            tasks[taskId] = parent.copy(status = OrionAgentTaskStatus.WAITING_CHILDREN)
            return true
        }
        override fun claimNext(nowEpochMillis: Long): OrionPersistedAgentTask? {
            tasks.values.filter { it.status == OrionAgentTaskStatus.WAITING_CHILDREN }.toList().forEach { parent ->
                val children = tasks.values.filter { it.parentTaskId == parent.id }
                if (children.isNotEmpty() && children.all {
                    it.status in setOf(OrionAgentTaskStatus.COMPLETED, OrionAgentTaskStatus.FAILED, OrionAgentTaskStatus.BLOCKED)
                }) {
                    tasks[parent.id] = if (children.all { it.status == OrionAgentTaskStatus.COMPLETED }) {
                        parent.copy(status = OrionAgentTaskStatus.COMPLETED,
                            output = children.joinToString("\\n") { it.output.orEmpty() })
                    } else parent.copy(status = OrionAgentTaskStatus.FAILED, errorCode = "child_task_failed")
                }
            }
            val task = tasks.values.firstOrNull { it.status == OrionAgentTaskStatus.QUEUED } ?: return null
            return task.copy(status = OrionAgentTaskStatus.RUNNING, attempt = task.attempt + 1)
                .also { tasks[task.id] = it }
        }
        override fun complete(taskId: String, output: String): Boolean {
            val task = tasks[taskId] ?: return false
            if (task.status != OrionAgentTaskStatus.RUNNING) return false
            tasks[taskId] = task.copy(status = OrionAgentTaskStatus.COMPLETED, output = output)
            reconcileParents()
            return true
        }
        override fun fail(taskId: String, errorCode: String, blocked: Boolean): Boolean {
            val task = tasks[taskId] ?: return false
            tasks[taskId] = task.copy(
                status = if (blocked) OrionAgentTaskStatus.BLOCKED else OrionAgentTaskStatus.FAILED,
                errorCode = errorCode
            )
            reconcileParents()
            return true
        }
        private fun reconcileParents() {
            tasks.values.filter { it.status == OrionAgentTaskStatus.WAITING_CHILDREN }.toList().forEach { parent ->
                val children = tasks.values.filter { it.parentTaskId == parent.id }
                if (children.isNotEmpty() && children.all {
                    it.status in setOf(OrionAgentTaskStatus.COMPLETED, OrionAgentTaskStatus.FAILED, OrionAgentTaskStatus.BLOCKED)
                }) {
                    tasks[parent.id] = if (children.all { it.status == OrionAgentTaskStatus.COMPLETED }) {
                        parent.copy(status = OrionAgentTaskStatus.COMPLETED,
                            output = children.joinToString("\\n") { it.output.orEmpty() })
                    } else parent.copy(status = OrionAgentTaskStatus.FAILED, errorCode = "child_task_failed")
                }
            }
        }
    }


    @Test fun parentMissionWaitsForAllChildrenAndAggregatesTheirResults() {
        val store = FakeStore()
        val parent = OrionPersistedAgentTask(
            "task-parent", "core-01", "core.lead", "Complex mission", "delegate",
            1_800_000_000_000L, status = OrionAgentTaskStatus.RUNNING, attempt = 1
        )
        store.tasks[parent.id] = parent
        store.tasks["task-child-a"] = OrionPersistedAgentTask(
            "task-child-a", "core-01", "core.architecture", "Architecture", "Inspect",
            1_800_000_000_001L, parentTaskId = parent.id
        )
        store.tasks["task-child-b"] = OrionPersistedAgentTask(
            "task-child-b", "core-01", "core.compatibility", "Compatibility", "Check",
            1_800_000_000_002L, parentTaskId = parent.id
        )
        assertTrue(store.awaitChildren(parent.id))
        assertEquals(OrionAgentTaskStatus.WAITING_CHILDREN, store.tasks[parent.id]?.status)

        val first = store.claimNext(1_800_000_000_010L)!!
        assertTrue(store.complete(first.id, "first result"))
        store.claimNext(1_800_000_000_020L)
        assertEquals(OrionAgentTaskStatus.WAITING_CHILDREN, store.tasks[parent.id]?.status)

        val second = store.claimNext(1_800_000_000_030L)!!
        assertTrue(store.complete(second.id, "second result"))
        // The final child completion must resolve the parent immediately; no extra
        // WorkManager wake-up or unrelated claimNext call may be required.
        assertEquals(OrionAgentTaskStatus.COMPLETED, store.tasks[parent.id]?.status)
        assertNull(store.claimNext(1_800_000_000_040L))
        assertEquals(OrionAgentTaskStatus.COMPLETED, store.tasks[parent.id]?.status)
        assertTrue(store.tasks[parent.id]?.output.orEmpty().contains("first result"))
        assertTrue(store.tasks[parent.id]?.output.orEmpty().contains("second result"))
    }

    @Test fun failedChildFailsWaitingParentImmediately() {
        val store = FakeStore()
        val parent = OrionPersistedAgentTask(
            "task-parent-fail", "core-01", "core.lead", "Complex mission", "delegate",
            1_800_000_000_000L, status = OrionAgentTaskStatus.RUNNING, attempt = 1
        )
        val child = OrionPersistedAgentTask(
            "task-child-fail", "core-01", "core.worker", "Implementation", "Implement",
            1_800_000_000_001L, parentTaskId = parent.id,
            status = OrionAgentTaskStatus.RUNNING, attempt = 1
        )
        store.tasks[parent.id] = parent
        store.tasks[child.id] = child
        assertTrue(store.awaitChildren(parent.id))
        assertTrue(store.fail(child.id, "agent_execution_failed", blocked = false))
        assertEquals(OrionAgentTaskStatus.FAILED, store.tasks[parent.id]?.status)
        assertEquals("child_task_failed", store.tasks[parent.id]?.errorCode)
    }

    @Test fun concurrentWorkersCannotRunSpecialistsAtTheSameTime() {
        val store = FakeStore()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val coordinator = OrionAgentOrchestrator(
            store,
            OrionAgentExecutor { _, prompt ->
                val current = active.incrementAndGet()
                peak.updateAndGet { previous -> maxOf(previous, current) }
                try {
                    if (prompt == "first") {
                        entered.countDown()
                        check(release.await(2, TimeUnit.SECONDS))
                    }
                    "done:$prompt"
                } finally {
                    active.decrementAndGet()
                }
            },
            OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_000L }
        )
        assertTrue(coordinator.submit("task-first", "core-01", "core.lead", "First", "first"))
        assertTrue(coordinator.submit("task-second", "core-01", "core.lead", "Second", "second"))
        val first = Thread { coordinator.runNext() }
        val second = Thread { coordinator.runNext() }
        first.start()
        assertTrue(entered.await(1, TimeUnit.SECONDS))
        second.start()
        Thread.sleep(80)
        assertEquals(1, peak.get())
        release.countDown()
        first.join(2_000)
        second.join(2_000)
        assertEquals(1, peak.get())
        assertEquals(OrionAgentTaskStatus.COMPLETED, store.tasks["task-first"]?.status)
        assertEquals(OrionAgentTaskStatus.COMPLETED, store.tasks["task-second"]?.status)
    }

    @Test fun submitsAndExecutesOnlyAnAuthorizedQueuedTask() {
        val store = FakeStore()
        var called = false
        val coordinator = OrionAgentOrchestrator(
            store, OrionAgentExecutor { agent, prompt -> called = true; "$agent:$prompt" },
            OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_000L }
        )
        assertTrue(coordinator.submit("task-01", "core-01", "core.lead", "Audit CORE", "Inspect existing contracts"))
        val result = coordinator.runNext()
        assertTrue(called)
        assertEquals(OrionAgentTaskStatus.COMPLETED, result?.status)
        assertEquals("core.lead:Inspect existing contracts", result?.output)
        assertEquals(OrionAgentTaskStatus.COMPLETED, store.tasks["task-01"]?.status)
    }

    @Test fun authorizationDenialPreventsProviderExecution() {
        val store = FakeStore()
        var calls = 0
        val coordinator = OrionAgentOrchestrator(
            store, OrionAgentExecutor { _, _ -> calls++; "should not run" },
            OrionAgentAuthorization { false },
            nowEpochMillis = { 1_800_000_000_000L }
        )
        assertTrue(coordinator.submit("task-02", "sentinel-01", "sentinel.lead", "Security audit", "Review permissions"))
        val result = coordinator.runNext()
        assertEquals(0, calls)
        assertEquals(OrionAgentTaskStatus.BLOCKED, result?.status)
        assertEquals("authorization_denied", result?.errorCode)
    }

    @Test fun providerFailureIsReportedWithoutLeakingExceptionText() {
        val store = FakeStore()
        val coordinator = OrionAgentOrchestrator(
            store, OrionAgentExecutor { _, _ -> error("private provider detail") },
            OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_000L }
        )
        assertTrue(coordinator.submit("task-03", "mind-01", "mind.lead", "Memory audit", "Inspect memory"))
        val result = coordinator.runNext()
        assertEquals(OrionAgentTaskStatus.FAILED, result?.status)
        assertEquals("agent_execution_failed", result?.errorCode)
        assertFalse(result?.errorCode.orEmpty().contains("private"))
    }

    @Test fun rejectsMalformedOrOversizedTasksAndDuplicateIds() {
        val store = FakeStore()
        val coordinator = OrionAgentOrchestrator(
            store, OrionAgentExecutor { _, _ -> "ok" }, OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_000L }, maxPromptCharacters = 10
        )
        assertFalse(coordinator.submit("Bad", "core-01", "core.lead", "Task", "prompt"))
        assertFalse(coordinator.submit("task-04", "core-01", "core.lead", "Task", "x".repeat(11)))
        assertTrue(coordinator.submit("task-05", "core-01", "core.lead", "Task", "valid"))
        assertFalse(coordinator.submit("task-05", "core-01", "core.lead", "Duplicate", "valid"))
        assertNull(coordinator.runNext()?.errorCode)
    }

    @Test fun doesNotReportCompletionWhenStoreCannotPersistIt() {
        val store = object : FakeStore() {
            override fun complete(taskId: String, output: String) = false
        }
        val coordinator = OrionAgentOrchestrator(
            store, OrionAgentExecutor { _, _ -> "finished" }, OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_000L }
        )
        assertTrue(coordinator.submit("task-06", "qa-01", "qa.lead", "Validate", "Run tests"))
        val result = coordinator.runNext()
        assertEquals(OrionAgentTaskStatus.FAILED, result?.status)
        assertEquals("task_completion_persistence_failed", result?.errorCode)
    }

    @Test fun submitMissionCreatesOneCoreAuthorizedSequentialStep() {
        val store = FakeStore()
        val objective = "Inspect architecture, identify gaps, implement and validate improvements."
        val orchestrator = OrionAgentOrchestrator(
            store,
            OrionAgentExecutor { _, _ -> error("execution must wait until the worker claims the step") },
            OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_000L }
        )

        assertTrue(orchestrator.submitMission(
            id = "mission-core-01",
            teamId = "core-01",
            title = "Audit and improve CORE",
            objective = objective
        ))
        val root = store.tasks["mission-core-01"]
        assertEquals("core-01", root?.agentId)
        assertEquals(OrionAgentTaskStatus.QUEUED, root?.status)
        assertEquals(objective, root?.prompt)
        assertFalse(root?.prompt?.startsWith(OrionAgentDelegationProtocol.REQUEST_PREFIX) == true)
    }

    @Test fun submitMissionRejectsUnknownTeamsIndependentQaAndNonLeadAgents() {
        val store = FakeStore()
        val orchestrator = OrionAgentOrchestrator(
            store, OrionAgentExecutor { _, _ -> "unused" },
            OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_000L }
        )

        assertFalse(orchestrator.submitMission("mission-unknown", "unknown", "Unknown", "Objective"))
        assertFalse(orchestrator.submitMission("mission-qa", "qa-01", "QA mission", "Implement features"))
        assertFalse(orchestrator.submitMission(
            "mission-specialist", "core-01", "Wrong level", "Objective", "core.architecture"
        ))
        assertTrue(store.tasks.isEmpty())
    }

    @Test fun submitMissionRejectsMismatchedLeadAndOversizedObjectives() {
        val store = FakeStore()
        val orchestrator = OrionAgentOrchestrator(
            store, OrionAgentExecutor { _, _ -> "unused" },
            OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_000L }
        )

        assertFalse(orchestrator.submitMission(
            "mission-mismatch", "core-01", "Wrong department", "Objective", "mind-01"
        ))
        assertFalse(orchestrator.submitMission(
            "mission-large", "core-01", "Too large", "x".repeat(12_001)
        ))
        assertTrue(store.tasks.isEmpty())
    }
}
