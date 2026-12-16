package com.orion.assistant.core

/** Task operations exposed to ORION through the same permission/audit/confirmation gate. */
object OrionTaskCapabilities {
    const val LIST_ID = "tasks.list"
    const val CREATE_ID = "tasks.create"
    const val COMPLETE_ID = "tasks.complete"

    fun register(registry: OrionCapabilityRegistry, manager: OrionTaskManager): Boolean {
        val list = registry.register(
            OrionCapabilityDescriptor(LIST_ID, "Consulter les tâches")
        ) {
            val limit = it["limit"]?.toIntOrNull()?.coerceIn(1, 100) ?: 20
            mapOf("tasks" to manager.listTasks(limit = limit).joinToString("\n") { task ->
                "${task.id}| ${task.state}| ${task.priority}| ${task.title}"
            })
        }
        val create = registry.register(
            OrionCapabilityDescriptor(CREATE_ID, "Créer une tâche", destructive = true)
        ) { args ->
            val result = manager.createTask(
                title = args["title"] ?: throw IllegalArgumentException("Titre requis."),
                description = args["description"].orEmpty(),
                dueAtMillis = args["dueAtMillis"]?.toLongOrNull(),
                reminderAtMillis = args["reminderAtMillis"]?.toLongOrNull(),
                priority = args["priority"]?.let { OrionTaskPriority.valueOf(it) } ?: OrionTaskPriority.NORMAL
            )
            if (!result.success) throw IllegalStateException(result.message)
            mapOf("taskId" to result.task!!.id, "title" to result.task.title)
        }
        val complete = registry.register(
            OrionCapabilityDescriptor(COMPLETE_ID, "Terminer une tâche", destructive = true)
        ) { args ->
            val result = manager.completeTask(args["id"] ?: throw IllegalArgumentException("ID requis."))
            if (!result.success) throw IllegalStateException(result.message)
            mapOf("taskId" to result.task!!.id, "state" to result.task.state.name)
        }
        return list && create && complete
    }
}
