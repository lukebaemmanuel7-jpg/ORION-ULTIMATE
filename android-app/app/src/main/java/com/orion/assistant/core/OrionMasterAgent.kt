package com.orion.assistant.core

/**
 * Dependency-aware task execution engine for the ORION Master Agent.
 * Planning and specialist implementations are injected real providers; this
 * engine never invents a plan or pretends an absent specialist exists.
 *
 * Calls are synchronous and must run off the Android main thread.
 */
data class OrionAgentTask(
    val id: String,
    val agentId: String,
    val instruction: String,
    val dependsOn: Set<String> = emptySet()
)

data class OrionAgentPlan(val tasks: List<OrionAgentTask>)

data class OrionAgentTaskContext(
    val originalRequest: String,
    val task: OrionAgentTask,
    val dependencyResults: Map<String, OrionAgentTaskResult>
)

data class OrionAgentTaskOutcome(
    val success: Boolean,
    val content: String,
    val retryable: Boolean = false,
    val artifacts: List<OrionKnowledgeItem> = emptyList()
)

fun interface OrionSpecialistAgent {
    fun execute(context: OrionAgentTaskContext): OrionAgentTaskOutcome
}

enum class OrionAgentTaskState { SUCCESS, FAILED, SKIPPED }

data class OrionAgentTaskResult(
    val taskId: String,
    val agentId: String,
    val state: OrionAgentTaskState,
    val content: String,
    val attempts: Int,
    val errorCode: String? = null,
    val artifacts: List<OrionKnowledgeItem> = emptyList()
)

data class OrionMasterAgentResult(
    val success: Boolean,
    val taskResults: Map<String, OrionAgentTaskResult>,
    val executionOrder: List<String>,
    val errorCode: String? = null
)

class OrionMasterAgent(
    specialists: Map<String, OrionSpecialistAgent>,
    private val maxTasks: Int = 32,
    private val maxAttempts: Int = 2,
    private val maxInstructionCharacters: Int = 8_192,
    private val maxResultCharacters: Int = 16_384
) {
    private val specialists = specialists.toMap()

    init {
        require(maxTasks > 0)
        require(maxAttempts in 1..5)
        require(maxInstructionCharacters > 0)
        require(maxResultCharacters > 0)
    }

    fun execute(originalRequest: String, plan: OrionAgentPlan): OrionMasterAgentResult {
        if (originalRequest.isBlank() || originalRequest.length > maxInstructionCharacters) {
            return rejected("invalid_original_request")
        }
        val tasks = plan.tasks
        if (tasks.isEmpty() || tasks.size > maxTasks) return rejected("invalid_task_count")
        if (tasks.map { it.id }.distinct().size != tasks.size) return rejected("duplicate_task_id")

        val byId = tasks.associateBy { it.id }
        for (task in tasks) {
            if (!task.id.matches(Regex("[a-zA-Z0-9_-]{1,64}")) ||
                task.agentId !in specialists ||
                task.instruction.isBlank() ||
                task.instruction.length > maxInstructionCharacters ||
                task.dependsOn.contains(task.id) ||
                task.dependsOn.any { it !in byId }
            ) return rejected("invalid_task_definition")
        }

        // Validate the entire dependency graph before invoking any specialist.
        // A cyclic plan must not partially execute unrelated side-effecting tasks.
        val unresolved = tasks.toMutableList()
        val resolvedIds = mutableSetOf<String>()
        while (unresolved.isNotEmpty()) {
            val ready = unresolved.filter { task -> task.dependsOn.all { it in resolvedIds } }
            if (ready.isEmpty()) return rejected("cyclic_or_unresolvable_dependencies")
            ready.forEach { task ->
                resolvedIds += task.id
                unresolved.remove(task)
            }
        }

        val results = linkedMapOf<String, OrionAgentTaskResult>()
        val executionOrder = mutableListOf<String>()
        val pending = tasks.toMutableList()

        while (pending.isNotEmpty()) {
            val ready = pending.filter { task -> task.dependsOn.all { it in results } }
            if (ready.isEmpty()) return rejected("cyclic_or_unresolvable_dependencies")

            for (task in ready) {
                pending.remove(task)
                val failedDependency = task.dependsOn
                    .mapNotNull(results::get)
                    .firstOrNull { it.state != OrionAgentTaskState.SUCCESS }
                if (failedDependency != null) {
                    results[task.id] = OrionAgentTaskResult(
                        taskId = task.id,
                        agentId = task.agentId,
                        state = OrionAgentTaskState.SKIPPED,
                        content = "",
                        attempts = 0,
                        errorCode = "dependency_failed"
                    )
                    continue
                }

                val agent = specialists.getValue(task.agentId)
                val dependencyResults = task.dependsOn.associateWith { results.getValue(it) }
                var attempts = 0
                var outcome: OrionAgentTaskOutcome? = null
                while (attempts < maxAttempts) {
                    attempts++
                    outcome = try {
                        agent.execute(
                            OrionAgentTaskContext(originalRequest, task, dependencyResults)
                        )
                    } catch (_: Exception) {
                        OrionAgentTaskOutcome(false, "", retryable = true)
                    }
                    if (outcome.success || !outcome.retryable) break
                }

                val validOutput = outcome?.content?.takeIf {
                    it.isNotBlank() && it.length <= maxResultCharacters
                }
                val artifacts = outcome?.artifacts.orEmpty()
                val validArtifacts = artifacts.size <= 32 && artifacts.all { artifact ->
                    artifact.title.isNotBlank() && artifact.content.isNotBlank() &&
                        artifact.title.length <= maxResultCharacters &&
                        artifact.content.length <= maxResultCharacters &&
                        (artifact.source == null || artifact.source.length <= maxResultCharacters)
                }
                val success = outcome?.success == true && validOutput != null && validArtifacts
                results[task.id] = OrionAgentTaskResult(
                    taskId = task.id,
                    agentId = task.agentId,
                    state = if (success) OrionAgentTaskState.SUCCESS else OrionAgentTaskState.FAILED,
                    content = if (success) validOutput.orEmpty() else "",
                    attempts = attempts,
                    errorCode = if (success) null else when {
                        outcome?.success == true && !validArtifacts -> "invalid_agent_artifacts"
                        outcome?.success == true -> "invalid_agent_output"
                        outcome?.retryable == true -> "retry_limit_reached"
                        else -> "agent_execution_failed"
                    },
                    artifacts = if (success) artifacts.toList() else emptyList()
                )
                if (success) executionOrder += task.id
            }
        }

        val allSucceeded = results.size == tasks.size &&
            results.values.all { it.state == OrionAgentTaskState.SUCCESS }
        return OrionMasterAgentResult(
            success = allSucceeded,
            taskResults = results.toMap(),
            executionOrder = executionOrder.toList(),
            errorCode = if (allSucceeded) null else "one_or_more_tasks_failed"
        )
    }

    private fun rejected(code: String) = OrionMasterAgentResult(
        success = false,
        taskResults = emptyMap(),
        executionOrder = emptyList(),
        errorCode = code
    )
}
