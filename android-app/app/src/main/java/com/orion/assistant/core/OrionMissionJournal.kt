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

data class OrionMissionCheckpoint(
    val missionId: String,
    val objective: String,
    val state: OrionMissionState,
    val tasks: List<OrionMissionTaskCheckpoint>,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val lastErrorCode: String? = null
)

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
