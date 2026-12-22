package com.orion.assistant.core

/** Task operations exposed to ORION through the same permission/audit/confirmation gate. */
object OrionTaskCapabilities {
    const val LIST_ID = "tasks.list"
    const val CREATE_ID = "tasks.create"
    const val COMPLETE_ID = "tasks.complete"
    const val ATTACH_REMINDER_ID = "tasks.attach_reminder"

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
        val attachReminder = registry.register(
            OrionCapabilityDescriptor(ATTACH_REMINDER_ID, "Associer un rappel Android à une tâche")
        ) { args ->
            val id = args["id"] ?: throw IllegalArgumentException("ID de tâche requis.")
            val reminderId = args["reminderId"]?.toIntOrNull()
                ?: throw IllegalArgumentException("ID de rappel invalide.")
            val result = manager.updateTask(id, reminderId = reminderId)
            if (!result.success) throw IllegalStateException(result.message)
            mapOf("taskId" to id, "reminderId" to reminderId.toString())
        }
        return list && create && complete && attachReminder
    }
}
