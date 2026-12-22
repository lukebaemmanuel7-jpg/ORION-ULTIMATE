package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

class OrionTaskManagerTest {
    private class MemoryStore : OrionTaskStore {
        var items = emptyList<OrionTask>()
        var failWrites = false
        override fun loadTasks() = items
        override fun saveTasks(tasks: List<OrionTask>): Boolean {
            if (failWrites) return false
            items = tasks.toList()
            return true
        }
    }

    @Test fun persistsAndRestoresTasks() {
        var now = 1_000_000L
        val store = MemoryStore()
        val manager = OrionTaskManager(store, { now })
        val created = manager.createTask("Réviser Kotlin", dueAtMillis = now + 3_600_000L) 
        assertTrue(created.success)
        val restored = OrionTaskManager(store, { now })
        assertEquals("Réviser Kotlin", restored.listTasks().single().title)
    }

    @Test fun reportsOverdueAndSuggestsUrgentTaskFirst() {
        var now = 5_000_000L
        val manager = OrionTaskManager(MemoryStore(), { now })
        val old = manager.createTask("Ancienne tâche", dueAtMillis = now + 1_000L).task!!
        manager.createTask("Urgente", priority = OrionTaskPriority.URGENT)
        now += 2_000L
        assertEquals(1, manager.overdueTasks().size)
        assertEquals("Urgente", manager.suggestNext()!!.title)
        assertEquals(1, manager.stats().overdue)
        assertEquals(old.id, manager.overdueTasks().single().id)
    }

    @Test fun failedPersistenceDoesNotMutateMemory() {
        val store = MemoryStore()
        val manager = OrionTaskManager(store)
        store.failWrites = true
        assertFalse(manager.createTask("Non persistée").success)
        assertTrue(manager.listTasks().isEmpty())
    }

    @Test fun completedTasksAreTerminal() {
        val manager = OrionTaskManager(MemoryStore())
        val task = manager.createTask("Terminer").task!!
        assertTrue(manager.completeTask(task.id).success)
        assertFalse(manager.updateTask(task.id, state = OrionTaskState.PENDING).success)
    }
}
