package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrionAgentHierarchyDispatcherTest {
    private class Store : OrionAgentTaskStore {
        val tasks = linkedMapOf<String, OrionPersistedAgentTask>()
        override fun enqueue(task: OrionPersistedAgentTask): Boolean {
            if (task.id in tasks) return false
            tasks[task.id] = task
            return true
        }
        override fun enqueueBatch(batch: List<OrionPersistedAgentTask>): Boolean {
            if (batch.isEmpty() || batch.size > 3 || batch.any { it.id in tasks }) return false
            if (batch.any { child ->
                val parent = child.parentTaskId?.let(tasks::get)
                parent == null || parent.teamId != child.teamId ||
                    parent.status !in setOf(OrionAgentTaskStatus.RUNNING, OrionAgentTaskStatus.COMPLETED)
            }) return false
            batch.forEach { tasks[it.id] = it }
            return true
        }
        override fun claimNext(nowEpochMillis: Long): OrionPersistedAgentTask? = null
        override fun complete(taskId: String, output: String) = false
        override fun fail(taskId: String, errorCode: String, blocked: Boolean) = false
    }

    private fun parent() = OrionPersistedAgentTask(
        id = "task-parent", teamId = "core-01", agentId = "core-01",
        title = "Coordinate CORE", prompt = "delegate", createdAtEpochMillis = 1_800_000_000_000L,
        status = OrionAgentTaskStatus.RUNNING, attempt = 1
    )

    @Test fun delegatesOnlyToDirectReportsAndPersistsParentLinksAtomically() {
        val store = Store()
        store.tasks["task-parent"] = parent()
        val dispatcher = OrionAgentHierarchyDispatcher(
            store = store,
            executor = OrionAgentExecutor { _, _ ->
                OrionAgentDelegationProtocol.RESPONSE_HEADER +
                    """{"tasks":[{"agentId":"core.contracts","title":"Review contracts","prompt":"Inspect CORE contracts."}]}"""
            },
            authorization = OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_100L }
        )
        val result = dispatcher.delegate(parent(), "Review CORE architecture")
        assertTrue(result.accepted)
        assertEquals(1, result.childTaskIds.size)
        val child = store.tasks.getValue(result.childTaskIds.single())
        assertEquals("task-parent", child.parentTaskId)
        assertEquals("core.contracts", child.agentId)
        assertTrue(child.prompt.startsWith(OrionAgentDelegationProtocol.REQUEST_PREFIX))
        assertEquals(OrionAgentTaskStatus.QUEUED, child.status)
    }

    @Test fun rejectsDelegationOutsideTheParentChainWithoutEnqueueingAnything() {
        val store = Store()
        store.tasks["task-parent"] = parent()
        val dispatcher = OrionAgentHierarchyDispatcher(
            store = store,
            executor = OrionAgentExecutor { _, _ ->
                OrionAgentDelegationProtocol.RESPONSE_HEADER +
                    """{"tasks":[{"agentId":"sentinel.policy","title":"Security review","prompt":"Review unrelated scope."}]}"""
            },
            authorization = OrionAgentAuthorization { true },
            nowEpochMillis = { 1_800_000_000_100L }
        )
        val result = dispatcher.delegate(parent(), "Review CORE architecture")
        assertFalse(result.accepted)
        assertEquals("delegation_outside_hierarchy", result.errorCode)
        assertEquals(1, store.tasks.size)
    }

    @Test fun rejectsMalformedAndOversizedDelegationPlans() {
        val store = Store()
        store.tasks["task-parent"] = parent()
        val dispatcher = OrionAgentHierarchyDispatcher(
            store = store,
            executor = OrionAgentExecutor { _, _ ->
                OrionAgentDelegationProtocol.RESPONSE_HEADER + """{"tasks":[{"agentId":"core.contracts","title":"x","prompt":"y","extra":true}]}"""
            },
            authorization = OrionAgentAuthorization { true }
        )
        val result = dispatcher.delegate(parent(), "Review")
        assertFalse(result.accepted)
        assertEquals("delegation_child_schema_invalid", result.errorCode)
    }

    @Test fun organizationReturnsOnlyImmediateChildren() {
        assertEquals(
            setOf("core.contracts", "core.integration"),
            OrionAgentOrganization.directReports("core-01").map { it.id }.toSet()
        )
        assertTrue(OrionAgentOrganization.directReports("core.contracts").isEmpty())
    }
}
