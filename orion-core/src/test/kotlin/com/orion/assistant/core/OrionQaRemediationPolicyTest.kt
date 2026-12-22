package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrionQaRemediationPolicyTest {
    private fun source(
        id: String = "task-source-01",
        teamId: String = "android-01",
        agentId: String = "android.jarvis"
    ) = OrionPersistedAgentTask(
        id = id, teamId = teamId, agentId = agentId,
        title = "Deliverable", prompt = "Do the work",
        createdAtEpochMillis = 1L,
        status = OrionAgentTaskStatus.COMPLETED,
        output = "Deliverable output", updatedAtEpochMillis = 2L
    )

    @Test
    fun permitsOneCorrectionForNeedsWorkOnCompletedNonQaTask() {
        val review = OrionQaReview(OrionQaVerdict.NEEDS_WORK, listOf("Evidence missing"))
        assertTrue(OrionQaRemediationPolicy.mayRemediate(source(), review))
    }

    @Test
    fun refusesPassBlockedQaTasksAndAlreadyCorrectedTasks() {
        assertFalse(OrionQaRemediationPolicy.mayRemediate(
            source(), OrionQaReview(OrionQaVerdict.PASS, emptyList())
        ))
        assertFalse(OrionQaRemediationPolicy.mayRemediate(
            source(), OrionQaReview(OrionQaVerdict.BLOCKED, listOf("Blocked"))
        ))
        assertFalse(OrionQaRemediationPolicy.mayRemediate(
            source(id = "fix-existing"), OrionQaReview(OrionQaVerdict.NEEDS_WORK, listOf("Still incomplete"))
        ))
        assertFalse(OrionQaRemediationPolicy.mayRemediate(
            source(teamId = "qa-01", agentId = "qa.core"),
            OrionQaReview(OrionQaVerdict.NEEDS_WORK, listOf("Invalid"))
        ))
    }

    @Test
    fun correctionIdentifierIsStableAndBoundedToValidTaskIds() {
        val first = OrionQaRemediationPolicy.correctionTaskId("task-source-01")
        val second = OrionQaRemediationPolicy.correctionTaskId("task-source-01")
        assertEquals(first, second)
        assertTrue(first.startsWith("fix-"))
    }
}
