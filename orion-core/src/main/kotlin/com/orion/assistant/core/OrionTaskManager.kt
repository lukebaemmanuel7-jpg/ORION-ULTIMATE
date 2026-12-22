package com.orion.assistant.core

import java.util.UUID

enum class OrionTaskState { PENDING, IN_PROGRESS, COMPLETED, CANCELLED }
enum class OrionTaskPriority { LOW, NORMAL, HIGH, URGENT }

data class OrionTask(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String = "",
    val state: OrionTaskState = OrionTaskState.PENDING,
    val priority: OrionTaskPriority = OrionTaskPriority.NORMAL,
    val dueAtMillis: Long? = null,
    val reminderAtMillis: Long? = null,
    val reminderId: Int? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    init {
        require(id.isNotBlank() && id.length <= 64)
        require(title.isNotBlank() && title.length <= 180)
        require(description.length <= 4_000)
        require(dueAtMillis == null || dueAtMillis > 0)
        require(reminderAtMillis == null || reminderAtMillis > 0)
        require(reminderId == null || reminderId > 0)
        require(createdAtMillis > 0 && updatedAtMillis >= createdAtMillis)
    }

    fun isOverdue(nowMillis: Long = System.currentTimeMillis()): Boolean =
        state != OrionTaskState.COMPLETED && state != OrionTaskState.CANCELLED &&
            dueAtMillis?.let { it < nowMillis } == true
}

interface OrionTaskStore {
    fun loadTasks(): List<OrionTask>
    fun saveTasks(tasks: List<OrionTask>): Boolean
}

data class OrionTaskStats(
    val total: Int, val pending: Int, val inProgress: Int,
    val completed: Int, val overdue: Int
)

data class OrionTaskMutationResult(
    val success: Boolean,
    val message: String,
    val task: OrionTask? = null
)

/** Personal task planner; deliberately distinct from agent execution missions. */
class OrionTaskManager(
    private val store: OrionTaskStore,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val maxTasks: Int = 256
) {
    private val lock = Any()
    private val tasks = LinkedHashMap<String, OrionTask>()

    init {
        require(maxTasks in 1..2_048)
        val loaded = store.loadTasks()
        require(loaded.size <= maxTasks && loaded.map { it.id }.distinct().size == loaded.size)
        loaded.forEach { tasks[it.id] = it }
    }

    fun createTask(
        title: String,
        description: String = "",
        dueAtMillis: Long? = null,
        reminderAtMillis: Long? = null,
        priority: OrionTaskPriority = OrionTaskPriority.NORMAL
    ): OrionTaskMutationResult = synchronized(lock) {
        val cleanTitle = title.trim()
        val cleanDescription = description.trim()
        if (cleanTitle.isEmpty() || cleanTitle.length > 180 || cleanDescription.length > 4_000)
            return@synchronized OrionTaskMutationResult(false, "Titre ou description invalide.")
        if (tasks.size >= maxTasks) return@synchronized OrionTaskMutationResult(false, "Limite de tâches atteinte.")
        if (dueAtMillis != null && dueAtMillis <= nowMillis())
            return@synchronized OrionTaskMutationResult(false, "L'échéance doit être future.")
        if (reminderAtMillis != null && (dueAtMillis == null || reminderAtMillis > dueAtMillis))
            return@synchronized OrionTaskMutationResult(false, "Le rappel doit précéder l'échéance.")
        val now = nowMillis()
        val task = OrionTask(
            title = cleanTitle, description = cleanDescription, priority = priority,
            dueAtMillis = dueAtMillis, reminderAtMillis = reminderAtMillis,
            createdAtMillis = now, updatedAtMillis = now
        )
        val candidate = LinkedHashMap(tasks).apply { put(task.id, task) }
        if (!store.saveTasks(candidate.values.toList()))
            return@synchronized OrionTaskMutationResult(false, "Échec de persistance : tâche non créée.")
        tasks[task.id] = task
        OrionTaskMutationResult(true, "Tâche créée.", task)
    }

    fun updateTask(
        id: String,
        state: OrionTaskState? = null,
        priority: OrionTaskPriority? = null,
        reminderId: Int? = null
    ): OrionTaskMutationResult = synchronized(lock) {
        val current = tasks[id] ?: return@synchronized OrionTaskMutationResult(false, "Tâche introuvable.")
        if (current.state == OrionTaskState.COMPLETED || current.state == OrionTaskState.CANCELLED)
            return@synchronized OrionTaskMutationResult(false, "Une tâche terminée ou annulée est immuable.")
        val updated = current.copy(
            state = state ?: current.state,
            priority = priority ?: current.priority,
            reminderId = reminderId ?: current.reminderId,
            updatedAtMillis = maxOf(nowMillis(), current.createdAtMillis)
        )
        val candidate = LinkedHashMap(tasks).apply { put(id, updated) }
        if (!store.saveTasks(candidate.values.toList()))
            return@synchronized OrionTaskMutationResult(false, "Échec de persistance.")
        tasks[id] = updated
        OrionTaskMutationResult(true, "Tâche mise à jour.", updated)
    }

    fun completeTask(id: String): OrionTaskMutationResult =
        updateTask(id, state = OrionTaskState.COMPLETED)

    fun listTasks(state: OrionTaskState? = null, limit: Int = 100): List<OrionTask> =
        synchronized(lock) {
            if (limit <= 0) return@synchronized emptyList()
            tasks.values.filter { state == null || it.state == state }
                .sortedWith(compareBy<OrionTask> { it.dueAtMillis ?: Long.MAX_VALUE }
                    .thenByDescending { it.priority.ordinal }.thenBy { it.createdAtMillis })
                .take(limit.coerceAtMost(maxTasks))
        }

    fun overdueTasks(): List<OrionTask> = synchronized(lock) {
        tasks.values.filter { it.isOverdue(nowMillis()) }
            .sortedBy { it.dueAtMillis }
    }

    fun suggestNext(): OrionTask? = synchronized(lock) {
        tasks.values.filter { it.state == OrionTaskState.PENDING || it.state == OrionTaskState.IN_PROGRESS }
            .minWithOrNull(
                compareByDescending<OrionTask> { it.priority.ordinal }
                    .thenBy { it.dueAtMillis ?: Long.MAX_VALUE }
                    .thenBy { it.createdAtMillis }
            )
    }

    fun stats(): OrionTaskStats = synchronized(lock) {
        OrionTaskStats(
            total = tasks.size,
            pending = tasks.values.count { it.state == OrionTaskState.PENDING },
            inProgress = tasks.values.count { it.state == OrionTaskState.IN_PROGRESS },
            completed = tasks.values.count { it.state == OrionTaskState.COMPLETED },
            overdue = tasks.values.count { it.isOverdue(nowMillis()) }
        )
    }
}
