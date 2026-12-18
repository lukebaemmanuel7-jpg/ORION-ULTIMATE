package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OrionMissionJournalTest {
    private fun runningCheckpoint(now: Long) = OrionMissionCheckpoint(
        missionId = "mission_transition",
        objective = "Complete a staged mission",
        state = OrionMissionState.RUNNING,
        tasks = listOf(
            OrionMissionTaskCheckpoint(
                taskId = "initial",
                agentId = "athena",
                state = OrionMissionTaskState.SUCCESS,
                attempts = 1,
                result = "Initial analysis complete",
                updatedAtEpochMillis = now,
                instruction = "Analyze the request"
            )
        ),
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now
    )

    @Test
    fun coreDecisionAndNewTaskAreProducedInOneCheckpointSnapshot() {
        val now = 1_000L
        val before = runningCheckpoint(now)
        val after = before.withCoreDecision(
            decision = OrionMissionDecisionCheckpoint(
                sequence = 1,
                decisionId = "continue_to_seshat",
                summary = "CORE identified a knowledge gap and authorized one next step",
                taskIds = listOf("lookup"),
                createdAtEpochMillis = now + 1
            ),
            newTasks = listOf(
                OrionMissionTaskCheckpoint(
                    taskId = "lookup",
                    agentId = "seshat",
                    state = OrionMissionTaskState.PENDING,
                    updatedAtEpochMillis = now + 1,
                    instruction = "Find the missing supporting knowledge",
                    dependsOn = setOf("initial")
                )
            ),
            updatedAtEpochMillis = now + 1
        )

        assertEquals(1, after.decisions.size)
        assertEquals("continue_to_seshat", after.decisions.single().decisionId)
        assertEquals(listOf("initial", "lookup"), after.tasks.map { it.taskId })
        assertEquals(OrionMissionTaskState.PENDING, after.tasks.last().state)
        assertEquals(before.tasks.size, 1)
        assertEquals(before.decisions.size, 0)
    }

    @Test
    fun coreDecisionMustReferenceEveryNewlyAuthorizedTask() {
        val now = 1_500L
        val before = runningCheckpoint(now)

        assertThrows(IllegalArgumentException::class.java) {
            before.withCoreDecision(
                decision = OrionMissionDecisionCheckpoint(
                    sequence = 1,
                    decisionId = "misbound_decision",
                    summary = "Decision does not identify the task it authorizes",
                    taskIds = listOf("initial"),
                    createdAtEpochMillis = now + 1
                ),
                newTasks = listOf(
                    OrionMissionTaskCheckpoint(
                        taskId = "lookup",
                        agentId = "seshat",
                        state = OrionMissionTaskState.PENDING,
                        updatedAtEpochMillis = now + 1,
                        instruction = "Find supporting knowledge",
                        dependsOn = setOf("initial")
                    )
                ),
                updatedAtEpochMillis = now + 1
            )
        }
    }

    @Test
    fun coreDecisionRejectsCyclicTaskBeforeAnyCheckpointCanBeSaved() {
        val now = 2_000L
        val before = runningCheckpoint(now)

        assertThrows(IllegalArgumentException::class.java) {
            before.withCoreDecision(
                decision = OrionMissionDecisionCheckpoint(
                    sequence = 1,
                    decisionId = "invalid_cycle",
                    summary = "This route is invalid",
                    taskIds = listOf("next"),
                    createdAtEpochMillis = now + 1
                ),
                newTasks = listOf(
                    OrionMissionTaskCheckpoint(
                        taskId = "next",
                        agentId = "seshat",
                        state = OrionMissionTaskState.PENDING,
                        updatedAtEpochMillis = now + 1,
                        instruction = "Invalid dependency",
                        dependsOn = setOf("next")
                    )
                ),
                updatedAtEpochMillis = now + 1
            )
        }
    }
}
