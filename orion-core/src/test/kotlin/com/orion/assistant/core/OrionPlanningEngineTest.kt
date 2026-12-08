package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrionPlanningEngineTest {
    private val now = 1_800_000_000_000L

    @Test fun ordersDependenciesBeforeHigherPriorityDependents() {
        val tasks = listOf(
            OrionPlanTask("finish", "Finish", 20, priority = 5, dependsOn = setOf("start")),
            OrionPlanTask("start", "Start", 10, priority = 1)
        )
        val result = OrionPlanningEngine.plan(tasks, now)
        assertTrue(result.isValid)
        assertEquals(listOf("start", "finish"), result.tasks.map { it.task.id })
        assertEquals(now + 10 * 60_000L, result.tasks[1].startEpochMillis)
    }

    @Test fun detectsDependencyCyclesAndUnknownDependencies() {
        val cycle = OrionPlanningEngine.plan(
            listOf(
                OrionPlanTask("a", "A", 10, dependsOn = setOf("b")),
                OrionPlanTask("b", "B", 10, dependsOn = setOf("a"))
            ), now
        )
        assertFalse(cycle.isValid)
        assertTrue(cycle.errors.any { it.contains("Cycle") })

        val unknown = OrionPlanningEngine.plan(
            listOf(OrionPlanTask("a", "A", 10, dependsOn = setOf("missing"))), now
        )
        assertFalse(unknown.isValid)
        assertTrue(unknown.errors.any { it.contains("inconnue") })
    }

    @Test fun propagatesCancelledDependencyAsBlockedInsteadOfCycle() {
        val tasks = listOf(
            OrionPlanTask("cancelled", "Cancelled", 10, status = OrionPlanTaskStatus.CANCELLED),
            OrionPlanTask("middle", "Middle", 10, dependsOn = setOf("cancelled")),
            OrionPlanTask("last", "Last", 10, dependsOn = setOf("middle"))
        )
        val result = OrionPlanningEngine.plan(tasks, now)
        assertTrue(result.isValid)
        assertEquals(OrionPlanRisk.DEPENDENCY_BLOCKED, result.tasks.first { it.task.id == "middle" }.risk)
        assertEquals(OrionPlanRisk.DEPENDENCY_BLOCKED, result.tasks.first { it.task.id == "last" }.risk)
    }

    @Test fun flagsDeadlinesWithoutExecutingTasks() {
        val task = OrionPlanTask("late", "Late task", 60, deadlineEpochMillis = now + 30 * 60_000L)
        val result = OrionPlanningEngine.plan(listOf(task), now)
        assertEquals(OrionPlanRisk.DEADLINE_AT_RISK, result.tasks.single().risk)
        assertEquals(now + 60 * 60_000L, result.tasks.single().endEpochMillis)
    }

    @Test fun rejectsInvalidTaskAndExcessiveTaskCount() {
        val invalid = OrionPlanningEngine.plan(listOf(OrionPlanTask("bad", " ", 0, priority = 8)), now)
        assertFalse(invalid.isValid)
        val excessive = OrionPlanningEngine.plan(
            (0..OrionPlanningEngine.MAX_TASKS).map { OrionPlanTask("task$it", "Task $it", 1) }, now
        )
        assertFalse(excessive.isValid)
    }
}
