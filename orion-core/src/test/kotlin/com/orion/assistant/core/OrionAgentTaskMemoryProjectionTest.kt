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
        assertEquals("Architecture CORE", record.subject)
        assertEquals("Livrable vérifié.", record.content)
        assertEquals("orion://agent-tasks/mission-001", record.source)
        assertFalse(record.content.contains("Ne pas conserver le prompt."))
    }

    @Test fun projectionIsDeterministicAndIdempotent() {
        val first = assertNotNull(OrionAgentTaskMemoryProjection.project(task()))
        val second = assertNotNull(OrionAgentTaskMemoryProjection.project(task()))
        assertEquals(first.id, second.id)
        assertEquals(first.fingerprint, second.fingerprint)
    }

    @Test fun rejectsNonCompletedTasksAndOversizedOutputs() {
        assertNull(OrionAgentTaskMemoryProjection.project(task(OrionAgentTaskStatus.QUEUED)))
        assertNull(OrionAgentTaskMemoryProjection.project(task(output = null)))
        assertNull(OrionAgentTaskMemoryProjection.project(task(output = "x".repeat(10_001))))
    }

    @Test fun rejectsInvalidTaskTimestamps() {
        assertNull(OrionAgentTaskMemoryProjection.project(task().copy(updatedAtEpochMillis = 99)))
    }
}
