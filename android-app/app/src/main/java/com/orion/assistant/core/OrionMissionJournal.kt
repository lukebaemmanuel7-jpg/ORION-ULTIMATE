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

data class OrionMissionDecisionCheckpoint(
    val sequence: Int,
    val decisionId: String,
    val summary: String,
    val taskIds: List<String>,
    val createdAtEpochMillis: Long
) {
    init {
        require(sequence > 0) { "Decision sequence must be positive" }
        require(decisionId.isNotBlank()) { "Decision ID must not be blank" }
        require(summary.isNotBlank()) { "Decision summary must not be blank" }
        require(taskIds.isNotEmpty()) { "A CORE decision must authorize at least one task" }
        require(taskIds.all { it.isNotBlank() }) { "Decision task IDs must not be blank" }
        require(taskIds.size == taskIds.toSet().size) { "Decision task IDs must be unique" }
    }
}

data class OrionMissionCheckpoint(
    val missionId: String,
    val objective: String,
    val state: OrionMissionState,
    val tasks: List<OrionMissionTaskCheckpoint>,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val lastErrorCode: String? = null,
    val decisions: List<OrionMissionDecisionCheckpoint> = emptyList()
) {
    /** Atomically projects a CORE authorization and its newly authorized tasks into a new snapshot. */
    fun withCoreDecision(
        decision: OrionMissionDecisionCheckpoint,
        newTasks: List<OrionMissionTaskCheckpoint>,
        updatedAtEpochMillis: Long
    ): OrionMissionCheckpoint {
        require(newTasks.isNotEmpty()) { "A CORE decision must add at least one task" }
        require(decision.sequence == decisions.size + 1) { "Decision sequence must be contiguous" }
        require(decisions.none { it.decisionId == decision.decisionId }) { "Decision ID already exists" }
        require(updatedAtEpochMillis >= this.updatedAtEpochMillis) { "Checkpoint timestamp cannot move backwards" }
        require(decision.createdAtEpochMillis <= updatedAtEpochMillis) {
            "Decision timestamp cannot exceed checkpoint timestamp"
        }

        val existingIds = tasks.map { it.taskId }
        require(existingIds.all { it.isNotBlank() } && existingIds.size == existingIds.toSet().size) {
            "Existing task IDs must be nonblank and unique"
        }
        val newIds = newTasks.map { it.taskId }
        require(newIds.all { it.isNotBlank() } && newIds.size == newIds.toSet().size) {
            "New task IDs must be nonblank and unique"
        }
        require(newIds.none { it in existingIds }) { "New task ID already exists" }
        require(decision.taskIds.size == newIds.size && decision.taskIds.toSet() == newIds.toSet()) {
            "CORE decision must reference exactly the tasks it authorizes"
        }

        val combinedTasks = tasks + newTasks
        val taskById = combinedTasks.associateBy { it.taskId }
        require(taskById.size == combinedTasks.size) { "Task IDs must be unique" }
        require(combinedTasks.all { task -> task.dependsOn.all { it in taskById } }) {
            "Task dependency references an unknown task"
        }

        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()
        fun visit(taskId: String): Boolean {
            if (taskId in visiting) return false
            if (taskId in visited) return true
            visiting += taskId
            for (dependency in taskById.getValue(taskId).dependsOn) {
                if (!visit(dependency)) return false
            }
            visiting -= taskId
            visited += taskId
            return true
        }
        for (taskId in taskById.keys) {
            require(visit(taskId)) { "Task dependency graph contains a cycle" }
        }

        return copy(
            tasks = combinedTasks,
            updatedAtEpochMillis = updatedAtEpochMillis,
            decisions = decisions + decision
        )
    }
}

/** Storage port. Implementations must persist atomically and reject malformed/oversized records. */
interface OrionMissionJournal {
    fun save(checkpoint: OrionMissionCheckpoint): Boolean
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
