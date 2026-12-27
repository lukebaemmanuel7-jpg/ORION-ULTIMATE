package com.orion.assistant.core

/**
 * Minimal execution boundary for ORION's specialist agents.
 *
 * This coordinator does not create model instances or grant capabilities. The
 * host injects a model-backed executor, an authorization policy and a durable
 * task store. A task is executable only when all three are supplied.
 */
enum class OrionAgentTaskStatus { QUEUED, RUNNING, WAITING_CHILDREN, COMPLETED, FAILED, BLOCKED, SUSPENDED }

data class OrionAgentTaskTransition(
    val fromStatus: OrionAgentTaskStatus?,
    val toStatus: OrionAgentTaskStatus,
    val atEpochMillis: Long,
    val reasonCode: String
)

data class OrionPersistedAgentTask(
    val id: String,
    val teamId: String,
    val agentId: String,
    val title: String,
    val prompt: String,
    val createdAtEpochMillis: Long,
    val status: OrionAgentTaskStatus = OrionAgentTaskStatus.QUEUED,
    val attempt: Int = 0,
    val output: String? = null,
    val errorCode: String? = null,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val parentTaskId: String? = null,
    val transitions: List<OrionAgentTaskTransition> = emptyList()
)

data class OrionAgentExecutionResult(
    val taskId: String,
    val status: OrionAgentTaskStatus,
    val output: String? = null,
    val errorCode: String? = null
)

/**
 * Implementations must make claimNext atomic across processes and persist every
 * state transition. The CORE intentionally provides no in-memory production
 * fallback: losing queued work on process death must not be silently accepted.
 */
interface OrionAgentTaskStore {
    fun enqueue(task: OrionPersistedAgentTask): Boolean
    /** Atomically persist a complete delegation batch; false means no child was added. */
    fun enqueueBatch(tasks: List<OrionPersistedAgentTask>): Boolean = false
    /** Read the already committed direct children of a mission, for idempotent delegation recovery. */
    fun childrenOf(parentTaskId: String): List<OrionPersistedAgentTask> = emptyList()
    fun claimNext(nowEpochMillis: Long): OrionPersistedAgentTask?
    /** Persist a parent as waiting until all its child tasks reach terminal states. */
    fun awaitChildren(taskId: String): Boolean = false
    fun complete(taskId: String, output: String): Boolean
    fun fail(taskId: String, errorCode: String, blocked: Boolean): Boolean
    /** Suspend a completed deliverable after an independent QA BLOCKED verdict, preserving its output. */
    fun suspendCompleted(taskId: String, reasonCode: String): Boolean = false
    /** Resume only through an explicit caller-supplied, bounded revised instruction. */
    fun resumeSuspended(taskId: String, revisedPrompt: String): Boolean = false
    /** Retry a terminal FAILED leaf task only after explicit revised instructions. */
    fun retryFailed(taskId: String, revisedPrompt: String): Boolean = false
    /** Requeue only allowlisted authorization/provider blocks; execution rechecks every permission. */
    fun retryBlocked(taskId: String, revisedPrompt: String): Boolean = false
    /** Move complete terminal mission trees to the separate encrypted archive. */
    fun archiveTerminalMissions(olderThanEpochMillis: Long, maxMissions: Int = 20): Int = 0
    /** Read-only archive snapshot; the active queue remains the execution source of truth. */
    fun archivedSnapshot(limit: Int = 40): List<OrionPersistedAgentTask> = emptyList()
}

/** Adapter to an already configured model/provider; never an API-key store. */
fun interface OrionAgentExecutor {
    fun execute(agentId: String, prompt: String): String
}

/** Must check team membership, agent availability and task-specific permissions. */
fun interface OrionAgentAuthorization {
    fun isAllowed(task: OrionPersistedAgentTask): Boolean
}

class OrionAgentOrchestrator(
    private val store: OrionAgentTaskStore,
    private val executor: OrionAgentExecutor,
    private val authorization: OrionAgentAuthorization,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    private val maxPromptCharacters: Int = 16_384,
    private val maxOutputCharacters: Int = 32_768,
    private val delegationDispatcher: OrionAgentHierarchyDispatcher? = null
) {
    init {
        require(maxPromptCharacters in 1..65_536)
        require(maxOutputCharacters in 1..131_072)
    }

    fun submit(
        id: String,
        teamId: String,
        agentId: String,
        title: String,
        prompt: String
    ): Boolean {
        val now = nowEpochMillis()
        if (now <= 0L ||
            !id.matches(ID_PATTERN) ||
            !teamId.matches(ID_PATTERN) ||
            !agentId.matches(ID_PATTERN) ||
            title.isBlank() || title.length > 160 ||
            title.any { it.code < 0x20 && it != '\t' } ||
            prompt.isBlank() || prompt.length > maxPromptCharacters
        ) return false

        return store.enqueue(
            OrionPersistedAgentTask(
                id = id,
                teamId = teamId,
                agentId = agentId,
                title = title,
                prompt = prompt,
                createdAtEpochMillis = now
            )
        )
    }

    /**
     * Submit a complex mission to a declared department lead. The mission is
     * persisted as one root task using the existing delegation protocol; actual
     * planning and child creation happen only when the authorized worker claims it.
     * Independent QA cannot be selected as a delivery department.
     */
    fun submitMission(
        id: String,
        teamId: String,
        title: String,
        objective: String,
        leadAgentId: String = OrionAgentOrganization.team(teamId)?.departmentLeadId.orEmpty()
    ): Boolean {
        val team = OrionAgentOrganization.team(teamId) ?: return false
        val lead = OrionAgentOrganization.agent(leadAgentId) ?: return false
        if (team.independent ||
            lead.level != OrionAgentOrganizationLevel.DEPARTMENT_LEAD ||
            lead.teamId != team.id ||
            lead.id != team.departmentLeadId ||
            objective.isBlank() || objective.length > 12_000
        ) return false

        return submit(
            id = id,
            teamId = team.id,
            agentId = lead.id,
            title = title,
            prompt = OrionAgentDelegationProtocol.wrap(objective)
        )
    }

    /**
     * Claims and executes at most one task. The store owns atomic claiming and
     * recovery of stale RUNNING tasks; this method never starts background work.
     */
    fun runNext(): OrionAgentExecutionResult? {
        val task = store.claimNext(nowEpochMillis()) ?: return null
        if (task.status != OrionAgentTaskStatus.RUNNING) {
            store.fail(task.id, "invalid_claim_state", blocked = true)
            return OrionAgentExecutionResult(task.id, OrionAgentTaskStatus.BLOCKED, errorCode = "invalid_claim_state")
        }

        if (!runCatching { authorization.isAllowed(task) }.getOrDefault(false)) {
            store.fail(task.id, "authorization_denied", blocked = true)
            return OrionAgentExecutionResult(task.id, OrionAgentTaskStatus.BLOCKED, errorCode = "authorization_denied")
        }

        if (task.prompt.startsWith(OrionAgentDelegationProtocol.REQUEST_PREFIX)) {
            val dispatcher = delegationDispatcher
            if (dispatcher == null) {
                store.fail(task.id, "delegation_unavailable", blocked = true)
                return OrionAgentExecutionResult(task.id, OrionAgentTaskStatus.BLOCKED, errorCode = "delegation_unavailable")
            }
            val delegated = dispatcher.delegate(
                task,
                task.prompt.removePrefix(OrionAgentDelegationProtocol.REQUEST_PREFIX)
            )
            if (!delegated.accepted) {
                store.fail(task.id, delegated.errorCode ?: "delegation_failed", blocked = false)
                return OrionAgentExecutionResult(
                    task.id, OrionAgentTaskStatus.FAILED,
                    errorCode = delegated.errorCode ?: "delegation_failed"
                )
            }
            val summary = if (delegated.childTaskIds.isEmpty()) {
                "No child task required."
            } else {
                "Delegated to ${delegated.childTaskIds.size} direct report(s): ${delegated.childTaskIds.joinToString(", ")}"
            }
            if (delegated.childTaskIds.isNotEmpty()) {
                if (!store.awaitChildren(task.id)) {
                    store.fail(task.id, "delegation_wait_persistence_failed", blocked = false)
                    return OrionAgentExecutionResult(
                        task.id, OrionAgentTaskStatus.FAILED,
                        errorCode = "delegation_wait_persistence_failed"
                    )
                }
                return OrionAgentExecutionResult(task.id, OrionAgentTaskStatus.WAITING_CHILDREN, output = summary)
            }
            if (!store.complete(task.id, summary)) {
                store.fail(task.id, "delegation_completion_persistence_failed", blocked = false)
                return OrionAgentExecutionResult(
                    task.id, OrionAgentTaskStatus.FAILED,
                    errorCode = "delegation_completion_persistence_failed"
                )
            }
            return OrionAgentExecutionResult(task.id, OrionAgentTaskStatus.COMPLETED, output = summary)
        }

        val output = try {
            executor.execute(task.agentId, task.prompt)
        } catch (_: Exception) {
            store.fail(task.id, "agent_execution_failed", blocked = false)
            return OrionAgentExecutionResult(task.id, OrionAgentTaskStatus.FAILED, errorCode = "agent_execution_failed")
        }

        if (output.isBlank() || output.length > maxOutputCharacters) {
            store.fail(task.id, "invalid_agent_output", blocked = false)
            return OrionAgentExecutionResult(task.id, OrionAgentTaskStatus.FAILED, errorCode = "invalid_agent_output")
        }
        if (!store.complete(task.id, output)) {
            store.fail(task.id, "task_completion_persistence_failed", blocked = false)
            return OrionAgentExecutionResult(
                task.id,
                OrionAgentTaskStatus.FAILED,
                errorCode = "task_completion_persistence_failed"
            )
        }
        return OrionAgentExecutionResult(task.id, OrionAgentTaskStatus.COMPLETED, output = output)
    }

    private companion object {
        val ID_PATTERN = Regex("[a-z][a-z0-9_.-]{1,63}")
    }
}
