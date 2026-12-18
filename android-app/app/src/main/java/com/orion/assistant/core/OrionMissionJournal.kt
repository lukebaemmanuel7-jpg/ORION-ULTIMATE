package com.orion.assistant.core

/** Durable mission lifecycle owned by CORE; execution state is never inferred from UI state. */
enum class OrionMissionState { PLANNED, RUNNING, PAUSED, COMPLETED, FAILED, CANCELLED }

enum class OrionMissionTaskState { PENDING, RUNNING, SUCCESS, FAILED, SKIPPED, NEEDS_CONFIRMATION }

data class OrionMissionTaskCheckpoint(
    val taskId: String,
    val agentId: String,
    val state: OrionMissionTaskState,
    val attempts: Int = 0,
    val result: String? = null,
    val errorCode: String? = null,
    val updatedAtEpochMillis: Long,
    val instruction: String = "",
    val dependsOn: Set<String> = emptySet(),
    val artifacts: List<OrionKnowledgeItem> = emptyList(),
    val retryable: Boolean = false
)

/** A durable CORE decision that changed or confirmed the mission's next steps. */
data class OrionMissionDecisionCheckpoint(
    val sequence: Int,
    val decisionId: String,
    val summary: String,
    val taskIds: List<String>,
    val createdAtEpochMillis: Long
)

data class OrionMissionCheckpoint(
    val missionId: String,
    val objective: String,
    val state: OrionMissionState,
    val tasks: List<OrionMissionTaskCheckpoint>,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val lastErrorCode: String? = null,
    /** Version of the CORE policy that produced the current mission graph. */
    val planningPolicyVersion: String = "core-sequential-v1",
    /** Ordered CORE decisions; each snapshot stores these with the task graph atomically. */
    val decisions: List<OrionMissionDecisionCheckpoint> = emptyList()
)
 
/** Build one indivisible CORE transition: decision and its newly authorized tasks share one snapshot. */
fun OrionMissionCheckpoint.withCoreDecision(
    decision: OrionMissionDecisionCheckpoint,
    newTasks: List<OrionMissionTaskCheckpoint>,
    updatedAtEpochMillis: Long
): OrionMissionCheckpoint {
    require(state == OrionMissionState.RUNNING || state == OrionMissionState.PAUSED)
    require(updatedAtEpochMillis >= this.updatedAtEpochMillis)
    require(decision.sequence == decisions.size + 1)
    require(decision.decisionId.matches(Regex("[A-Za-z0-9_-]{1,64}")))
    require(decisions.none { it.decisionId == decision.decisionId })
    require(decision.summary.isNotBlank() && decision.summary.length <= 16_384)
    require(newTasks.isNotEmpty())
    require(tasks.size + newTasks.size <= 32)
    val existingIds = tasks.map { it.taskId }.toSet()
    val newIds = newTasks.map { it.taskId }
    require(newIds.distinct().size == newIds.size && newIds.none { it in existingIds })
    val allIds = existingIds + newIds
    require(newTasks.all { task ->
        task.state == OrionMissionTaskState.PENDING &&
            task.attempts == 0 && task.result == null && task.errorCode == null &&
            !task.retryable && task.taskId.matches(Regex("[A-Za-z0-9_-]{1,64}")) &&
            task.agentId.matches(Regex("[A-Za-z0-9_-]{1,64}")) &&
            task.instruction.isNotBlank() && task.instruction.length <= 16_384 &&
            task.dependsOn.size <= 32 && task.taskId !in task.dependsOn &&
            task.dependsOn.all { it in allIds }
    })
    require(decision.taskIds.isNotEmpty() &&
        decision.taskIds.distinct().size == decision.taskIds.size &&
        decision.taskIds.all { it in allIds } &&
        newIds.all { it in decision.taskIds })
    require(decision.createdAtEpochMillis in createdAtEpochMillis..updatedAtEpochMillis)
    val next = copy(
        state = OrionMissionState.RUNNING,
        tasks = tasks + newTasks,
        updatedAtEpochMillis = updatedAtEpochMillis,
        lastErrorCode = null,
        decisions = decisions + decision
    )
    // Validate the full graph, including dependencies across old and newly added tasks.
    val unresolved = next.tasks.toMutableList()
    val resolved = mutableSetOf<String>()
    while (unresolved.isNotEmpty()) {
        val ready = unresolved.filter { task -> task.dependsOn.all { it in resolved } }
        require(ready.isNotEmpty()) { "CORE decision creates a cyclic mission graph." }
        ready.forEach { task ->
            resolved += task.taskId
            unresolved.remove(task)
        }
    }
    return next
}

/** Storage port. Implementations must persist atomically and reject malformed/oversized records. */
interface OrionMissionJournal {
    fun save(checkpoint: OrionMissionCheckpoint): Boolean

    /**
     * Persist a CORE decision and all tasks it authorizes as one checkpoint snapshot.
     * The caller must not dispatch any added task unless this returns true.
     */
    fun saveCoreTransition(
        current: OrionMissionCheckpoint,
        decision: OrionMissionDecisionCheckpoint,
        newTasks: List<OrionMissionTaskCheckpoint>,
        updatedAtEpochMillis: Long
    ): Boolean = runCatching {
        save(current.withCoreDecision(decision, newTasks, updatedAtEpochMillis))
    }.getOrDefault(false)
    fun load(missionId: String): OrionMissionCheckpoint?
    fun list(limit: Int = 20): List<OrionMissionCheckpoint>
    fun delete(missionId: String): Boolean
}

object NoOpOrionMissionJournal : OrionMissionJournal {
    override fun save(checkpoint: OrionMissionCheckpoint) = false
    override fun load(missionId: String): OrionMissionCheckpoint? = null
    override fun list(limit: Int) = emptyList<OrionMissionCheckpoint>()
    override fun delete(missionId: String) = false
}
