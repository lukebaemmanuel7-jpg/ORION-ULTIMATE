package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OrionAgentTaskMemoryProjectionTest {
    private fun task(
        status: OrionAgentTaskStatus = OrionAgentTaskStatus.COMPLETED,
        output: String? = "Livrable vérifié."
    ) = OrionPersistedAgentTask(
        id = "mission-001",
        teamId = "core-01",
        agentId = "core.architecture",
        title = "Architecture CORE",
        prompt = "Ne pas conserver le prompt.",
        createdAtEpochMillis = 100,
        status = status,
        output = output,
        updatedAtEpochMillis = 200
    )

    @Test fun completedOutputProjectsOnlyIntoTaskDomain() {
        val record = assertNotNull(OrionAgentTaskMemoryProjection.project(task()))
        assertEquals(MemoryDomain.TASK, record.domain)
        assertEquals("Architecture CORE [mission-001]", record.subject)
        assertEquals("Livrable vérifié.", record.content)
        assertEquals("orion://agent-tasks/mission-001", record.source)
        assertFalse(record.content.contains("Ne pas conserver le prompt."))
    }

    @Test fun projectionIsDeterministicAndIdempotent() {
        val first = assertNotNull(OrionAgentTaskMemoryProjection.project(task()))
        val second = assertNotNull(OrionAgentTaskMemoryProjection.project(task()))
        assertEquals(first.id, second.id)
        assertEquals(first.fingerprint, second.fingerprint)
        val otherMission = assertNotNull(
            OrionAgentTaskMemoryProjection.project(task().copy(id = "mission-002"))
        )
        assertFalse(first.id == otherMission.id)
    }

    @Test fun rejectsNonCompletedTasksAndOversizedOutputs() {
        assertNull(OrionAgentTaskMemoryProjection.project(task(OrionAgentTaskStatus.QUEUED)))
        assertNull(OrionAgentTaskMemoryProjection.project(task().copy(teamId = "qa-01", agentId = "qa.core")))
        assertNull(OrionAgentTaskMemoryProjection.project(task(output = null)))
        assertNull(OrionAgentTaskMemoryProjection.project(task(output = "x".repeat(10_001))))
    }

    @Test fun reconciliationRemovesSuspendedProjectionAndRefreshesChangedMetadata() {
        val completedTask = task()
        val expected = assertNotNull(OrionAgentTaskMemoryProjection.project(completedTask))
        val suspendedTask = task().copy(id = "mission-stale", status = OrionAgentTaskStatus.SUSPENDED)
        val stale = assertNotNull(OrionAgentTaskMemoryProjection.project(task().copy(id = "mission-stale")))
        val unrelated = MemoryRecord(
            id = "a".repeat(32), domain = MemoryDomain.KNOWLEDGE,
            category = "science", subject = "Physics", content = "Independent knowledge",
            source = "orion://knowledge/physics", tags = emptySet(),
            createdAtEpochMillis = 100, updatedAtEpochMillis = 200,
            importance = 50, fingerprint = "b".repeat(64)
        )

        val plan = OrionAgentTaskMemoryReconciler.plan(
            listOf(completedTask, suspendedTask),
            listOf(expected.copy(updatedAtEpochMillis = 199), stale, unrelated)
        )

        assertEquals(listOf(stale.id), plan.removeIds)
        assertEquals(listOf(expected), plan.upsertRecords)
    }

    @Test fun reconciliationDoesNotRemoveNonAgentTaskRecords() {
        val unrelated = MemoryRecord(
            id = "c".repeat(32), domain = MemoryDomain.TASK,
            category = "user-task", subject = "My reminder", content = "Bring notebook",
            source = "orion://user/tasks/1", tags = emptySet(),
            createdAtEpochMillis = 100, updatedAtEpochMillis = 200,
            importance = 50, fingerprint = "d".repeat(64)
        )
        val plan = OrionAgentTaskMemoryReconciler.plan(emptyList(), listOf(unrelated))
        assertTrue(plan.removeIds.isEmpty())
        assertTrue(plan.upsertRecords.isEmpty())
    }

    @Test fun rejectsInvalidTaskTimestamps() {
        assertNull(OrionAgentTaskMemoryProjection.project(task().copy(updatedAtEpochMillis = 99)))
    }
}
