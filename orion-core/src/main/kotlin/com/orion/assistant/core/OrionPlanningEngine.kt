package com.orion.assistant.core

enum class OrionPlanTaskStatus { PENDING, COMPLETED, CANCELLED, BLOCKED }
enum class OrionPlanRisk { ON_TRACK, DEADLINE_AT_RISK, DEPENDENCY_BLOCKED }

data class OrionPlanTask(
    val id: String,
    val title: String,
    val estimateMinutes: Int,
    val priority: Int = 3,
    val deadlineEpochMillis: Long? = null,
    val dependsOn: Set<String> = emptySet(),
    val status: OrionPlanTaskStatus = OrionPlanTaskStatus.PENDING
)

data class OrionPlannedTask(
    val task: OrionPlanTask,
    val startEpochMillis: Long?,
    val endEpochMillis: Long?,
    val risk: OrionPlanRisk
)

data class OrionPlanResult(
    val tasks: List<OrionPlannedTask>,
    val errors: List<String>,
    val generatedAtEpochMillis: Long
) {
    val isValid: Boolean get() = errors.isEmpty()
}

/**
 * Deterministic, side-effect-free task planner. It proposes a schedule only:
 * it never creates calendar events, reminders, or executes tasks.
 */
object OrionPlanningEngine {
    const val MAX_TASKS = 256
    const val MAX_ESTIMATE_MINUTES = 7 * 24 * 60

    fun plan(tasks: List<OrionPlanTask>, nowEpochMillis: Long): OrionPlanResult {
        val errors = mutableListOf<String>()
        if (nowEpochMillis <= 0L) errors += "Horodatage de planification invalide."
        if (tasks.size > MAX_TASKS) errors += "Le plan dépasse $MAX_TASKS tâches."
        val ids = tasks.map { it.id }
        if (ids.distinct().size != ids.size) errors += "Identifiants de tâches dupliqués."
        tasks.forEach { task ->
            if (!task.id.matches(Regex("[A-Za-z0-9_.-]{1,64}"))) errors += "Identifiant invalide : ${task.id.take(64)}."
            if (task.title.isBlank() || task.title.length > 160 || task.title.any { it.code < 0x20 && it != '\\t' }) {
                errors += "Titre invalide pour la tâche ${task.id.take(64)}."
            }
            if (task.estimateMinutes !in 1..MAX_ESTIMATE_MINUTES) errors += "Durée invalide pour ${task.id.take(64)}."
            if (task.priority !in 1..5) errors += "Priorité invalide pour ${task.id.take(64)}."
            if (task.deadlineEpochMillis?.let { it <= 0L } == true) errors += "Échéance invalide pour ${task.id.take(64)}."
            if (task.id in task.dependsOn) errors += "Une tâche ne peut pas dépendre d'elle-même : ${task.id.take(64)}."
            if (task.dependsOn.size > MAX_TASKS) errors += "Trop de dépendances pour ${task.id.take(64)}."
        }
        val known = ids.toSet()
        tasks.forEach { task ->
            if (task.dependsOn.any { it !in known }) errors += "Dépendance inconnue pour ${task.id.take(64)}."
        }
        if (errors.isNotEmpty()) return OrionPlanResult(emptyList(), errors.distinct(), nowEpochMillis)

        val byId = tasks.associateBy { it.id }
        val indegree = tasks.associate { task ->
            task.id to task.dependsOn.count { byId[it]?.status != OrionPlanTaskStatus.COMPLETED }
        }.toMutableMap()
        val dependents = tasks.associate { it.id to mutableListOf<String>() }
        tasks.forEach { task ->
            task.dependsOn.filter { byId[it]?.status != OrionPlanTaskStatus.COMPLETED }
                .forEach { dependency -> dependents.getValue(dependency).add(task.id) }
        }
        val ready = tasks.filter { indegree.getValue(it.id) == 0 && it.status == OrionPlanTaskStatus.PENDING }
            .toMutableList()
        val ordered = mutableListOf<OrionPlanTask>()
        val comparator = compareByDescending<OrionPlanTask> { it.priority }
            .thenBy { it.deadlineEpochMillis ?: Long.MAX_VALUE }
            .thenBy { it.id }
        while (ready.isNotEmpty()) {
            ready.sortWith(comparator)
            val next = ready.removeAt(0)
            ordered += next
            dependents.getValue(next.id).forEach { dependent ->
                indegree[dependent] = indegree.getValue(dependent) - 1
                if (indegree.getValue(dependent) == 0) {
                    byId[dependent]?.takeIf { it.status == OrionPlanTaskStatus.PENDING }?.let(ready::add)
                }
            }
        }
        val pendingCount = tasks.count { it.status == OrionPlanTaskStatus.PENDING }
        if (ordered.size != pendingCount) {
            return OrionPlanResult(emptyList(), listOf("Cycle détecté dans les dépendances du plan."), nowEpochMillis)
        }

        val result = mutableListOf<OrionPlannedTask>()
        tasks.filter { it.status != OrionPlanTaskStatus.PENDING }.forEach { task ->
            val risk = if (task.status == OrionPlanTaskStatus.BLOCKED) OrionPlanRisk.DEPENDENCY_BLOCKED else OrionPlanRisk.ON_TRACK
            result += OrionPlannedTask(task, null, null, risk)
        }
        var cursor = nowEpochMillis
        val blockedIds = tasks.filter { it.status == OrionPlanTaskStatus.CANCELLED || it.status == OrionPlanTaskStatus.BLOCKED }
            .map { it.id }.toMutableSet()
        ordered.forEach { task ->
            val failedDependency = task.dependsOn.any { it in blockedIds }
            if (failedDependency) {
                blockedIds += task.id
                result += OrionPlannedTask(task, null, null, OrionPlanRisk.DEPENDENCY_BLOCKED)
            } else {
                val duration = task.estimateMinutes.toLong() * 60_000L
                val end = if (cursor > Long.MAX_VALUE - duration) Long.MAX_VALUE else cursor + duration
                val risk = if (task.deadlineEpochMillis != null && end > task.deadlineEpochMillis)
                    OrionPlanRisk.DEADLINE_AT_RISK else OrionPlanRisk.ON_TRACK
                result += OrionPlannedTask(task, cursor, end, risk)
                cursor = end
            }
        }
        val orderIndex = ordered.mapIndexed { index, task -> task.id to index }.toMap()
        return OrionPlanResult(
            result.sortedWith(compareBy<OrionPlannedTask> {
                orderIndex[it.task.id] ?: Int.MAX_VALUE
            }.thenBy { it.task.id }),
            emptyList(),
            nowEpochMillis
        )
    }
}
