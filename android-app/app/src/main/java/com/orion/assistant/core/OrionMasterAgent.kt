package com.orion.assistant.core

import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

private const val ORION_MASTER_PLANNING_POLICY_VERSION = "core-sequential-v1"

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

/** Cancellation signal shared by the mission owner and its specialists. */
class OrionMissionCancellationToken {
    private val requested = AtomicBoolean(false)
    fun cancel(): Boolean = requested.compareAndSet(false, true)
    val isCancellationRequested: Boolean get() = requested.get()
}

fun interface OrionUrgentKnowledgeRequester {
    fun request(
        query: String,
        domain: String,
        reason: String,
        critical: Boolean = true,
        maxResults: Int = 5
    ): OrionKnowledgeAcquisitionResult?
}

data class OrionAgentTaskContext(
    val originalRequest: String,
    val task: OrionAgentTask,
    val dependencyResults: Map<String, OrionAgentTaskResult>,
    val collaboration: OrionAgentCollaborationContext? = null,
    val missionId: String = task.id,
    private val urgentKnowledgeRequester: OrionUrgentKnowledgeRequester? = null,
    val inboxKnowledge: List<OrionKnowledgeItem> = emptyList(),
    val learningProgressRepository: OrionLearningProgressRepository? = null,
    val conversation: List<OrionConversationTurn> = emptyList(),
    val cancellationToken: OrionMissionCancellationToken = OrionMissionCancellationToken()
) {
    /** Any specialist can ask SESHAT immediately when a concrete mission gap blocks it. */
    fun requestKnowledgeUrgently(
        query: String,
        domain: String,
        reason: String,
        recipients: Set<String> = setOf(task.agentId),
        critical: Boolean = true,
        maxResults: Int = 5
    ): OrionKnowledgeAcquisitionResult? {
        // A specialist may request knowledge for itself, but it cannot choose
        // additional inbox recipients. Cross-agent delivery is a CORE routing
        // decision and must not be delegated to model-controlled arguments.
        if (recipients != setOf(task.agentId)) return null
        return urgentKnowledgeRequester?.request(
            query = query,
            domain = domain,
            reason = reason,
            critical = critical,
            maxResults = maxResults
        )
    }
}

data class OrionAgentTaskOutcome(
    val success: Boolean,
    val content: String,
    val retryable: Boolean = false,
    val artifacts: List<OrionKnowledgeItem> = emptyList(),
    val knowledgeGap: OrionKnowledgeGapSignal? = null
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
    val artifacts: List<OrionKnowledgeItem> = emptyList(),
    val knowledgeGap: OrionKnowledgeGapSignal? = null,
    val retryable: Boolean = false
)

data class OrionMasterAgentResult(
    val success: Boolean,
    val taskResults: Map<String, OrionAgentTaskResult>,
    val executionOrder: List<String>,
    val errorCode: String? = null,
    val collaborationAudit: List<OrionAgentCollaborationAuditEntry> = emptyList(),
    val missionId: String? = null
)

class OrionMasterAgent(
    specialists: Map<String, OrionSpecialistAgent>,
    private val maxTasks: Int = 32,
    private val maxAttempts: Int = 2,
    maxParallelism: Int = 1,
    private val maxInstructionCharacters: Int = 8_192,
    private val maxResultCharacters: Int = 16_384,
    private val maxTaskDurationMillis: Long = 30_000L,
    private val maxPlanDurationMillis: Long = 90_000L,
    private val collaborationHub: OrionAgentCollaborationHub = OrionAgentCollaborationHub(),
    private val urgentKnowledgeRequestRouter: OrionUrgentKnowledgeRequestRouter? = null,
    private val knowledgeInboxReader: OrionKnowledgeInboxReader = NoOpOrionKnowledgeInboxReader,
    private val learningProgressRepository: OrionLearningProgressRepository? = null
) {
    private val specialists = specialists.toMap()
    @Volatile private var nonCooperativeWorkerDetected = false

    init {
        require(maxTasks > 0)
        require(maxAttempts in 1..5)
        // Kept as a source-compatible constructor argument. ORION intentionally
        // executes one specialist at a time; parallelism is not an operational mode.
        require(maxParallelism in 1..8)
        require(maxInstructionCharacters > 0)
        require(maxResultCharacters > 0)
        require(maxTaskDurationMillis in 100L..300_000L)
        require(maxPlanDurationMillis in 1_000L..600_000L)
    }

    @Synchronized
    fun execute(
        originalRequest: String,
        plan: OrionAgentPlan,
        conversation: List<OrionConversationTurn> = emptyList(),
        missionId: String? = null,
        checkpointListener: ((OrionMissionCheckpoint) -> Boolean)? = null,
        resumeFrom: OrionMissionCheckpoint? = null,
        confirmedTaskIds: Set<String> = emptySet(),
        cancellationToken: OrionMissionCancellationToken = OrionMissionCancellationToken()
    ): OrionMasterAgentResult {
        if (nonCooperativeWorkerDetected) return rejected("specialist_worker_not_terminated")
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

        val stableMissionId = missionId?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,64}")) }
            ?: java.util.UUID.randomUUID().toString()
        if (resumeFrom != null) {
            // A completed or merely planned checkpoint is not a resumable mission.
            // Recovery is restricted to interrupted/unfinished lifecycle states.
            if (resumeFrom.state !in setOf(
                    OrionMissionState.CANCELLED,
                    OrionMissionState.FAILED,
                    OrionMissionState.PAUSED,
                    OrionMissionState.RUNNING
                )
            ) return rejected("mission_checkpoint_state_not_resumable")
            val storedTasks = resumeFrom.tasks.associateBy { it.taskId }
            if (resumeFrom.planningPolicyVersion != ORION_MASTER_PLANNING_POLICY_VERSION ||
                resumeFrom.missionId != stableMissionId ||
                resumeFrom.objective != originalRequest ||
                storedTasks.size != tasks.size ||
                tasks.any { task ->
                    val stored = storedTasks[task.id]
                    stored == null || stored.agentId != task.agentId ||
                        stored.instruction != task.instruction ||
                        stored.dependsOn != task.dependsOn
                } ||
                confirmedTaskIds.any { id ->
                    val stored = storedTasks[id]
                    stored == null || !canRetryStoredTask(stored)
                }
            ) return rejected("mission_checkpoint_mismatch")
        }
        val collaborationSession = collaborationHub.openMission(tasks.map { it.agentId }.toSet(), stableMissionId)
        val results = linkedMapOf<String, OrionAgentTaskResult>()
        val executionOrder = mutableListOf<String>()
        if (resumeFrom != null) {
            resumeFrom.tasks.forEach { stored ->
                when (stored.state) {
                    OrionMissionTaskState.SUCCESS -> {
                        results[stored.taskId] = OrionAgentTaskResult(
                            taskId = stored.taskId, agentId = stored.agentId,
                            state = OrionAgentTaskState.SUCCESS, content = stored.result.orEmpty(),
                            attempts = stored.attempts,
                            artifacts = stored.artifacts
                        )
                        executionOrder += stored.taskId
                    }
                    OrionMissionTaskState.RUNNING, OrionMissionTaskState.NEEDS_CONFIRMATION -> {
                        if (!canRetryStoredTask(stored)) {
                            results[stored.taskId] = OrionAgentTaskResult(
                                taskId = stored.taskId, agentId = stored.agentId,
                                state = OrionAgentTaskState.FAILED, content = "",
                                attempts = stored.attempts,
                                errorCode = stored.errorCode ?: "retry_limit_reached"
                            )
                        } else if (stored.taskId !in confirmedTaskIds) {
                            results[stored.taskId] = OrionAgentTaskResult(
                                taskId = stored.taskId, agentId = stored.agentId,
                                state = OrionAgentTaskState.FAILED, content = "",
                                attempts = stored.attempts,
                                errorCode = "confirmation_required",
                                retryable = true
                            )
                        }
                    }
                    OrionMissionTaskState.FAILED -> {
                        if (canRetryStoredTask(stored) && stored.taskId !in confirmedTaskIds) {
                            results[stored.taskId] = OrionAgentTaskResult(
                                taskId = stored.taskId, agentId = stored.agentId,
                                state = OrionAgentTaskState.FAILED, content = "",
                                attempts = stored.attempts,
                                errorCode = "confirmation_required",
                                retryable = true
                            )
                        } else if (!canRetryStoredTask(stored)) {
                            results[stored.taskId] = OrionAgentTaskResult(
                                taskId = stored.taskId, agentId = stored.agentId,
                                state = OrionAgentTaskState.FAILED, content = "",
                                attempts = stored.attempts,
                                errorCode = stored.errorCode ?: "non_retryable_failure"
                            )
                        }
                    }
                    OrionMissionTaskState.PENDING, OrionMissionTaskState.SKIPPED -> Unit
                }
            }
        }
        val pending = tasks.filter { it.id !in results }.toMutableList()
        val runningTaskIds = mutableSetOf<String>()
        val createdAt = resumeFrom?.createdAtEpochMillis ?: System.currentTimeMillis()
        var checkpointHealthy = true
        fun emitCheckpoint(state: OrionMissionState, errorCode: String? = null): Boolean {
            val now = System.currentTimeMillis()
            val snapshot = OrionMissionCheckpoint(
                missionId = stableMissionId,
                objective = originalRequest.take(16_384),
                state = state,
                tasks = tasks.map { task ->
                    val result = results[task.id]
                    val taskState = when {
                        result?.state == OrionAgentTaskState.SUCCESS -> OrionMissionTaskState.SUCCESS
                        result?.errorCode in setOf("confirmation_required", "mission_cancelled_outcome_unknown") -> OrionMissionTaskState.NEEDS_CONFIRMATION
                        result?.state == OrionAgentTaskState.FAILED -> OrionMissionTaskState.FAILED
                        result?.state == OrionAgentTaskState.SKIPPED -> OrionMissionTaskState.SKIPPED
                        task.id in runningTaskIds -> OrionMissionTaskState.RUNNING
                        else -> OrionMissionTaskState.PENDING
                    }
                    val taskAttempts = result?.attempts
                        ?: resumeFrom?.tasks?.firstOrNull { it.taskId == task.id }?.attempts
                        ?: 0
                    OrionMissionTaskCheckpoint(
                        taskId = task.id,
                        agentId = task.agentId,
                        state = taskState,
                        attempts = taskAttempts,
                        retryable = result?.retryable
                            ?: (task.id in runningTaskIds && taskAttempts < maxAttempts),
                        result = result?.content?.takeIf { it.isNotBlank() }?.take(maxResultCharacters),
                        errorCode = result?.errorCode,
                        updatedAtEpochMillis = now,
                        instruction = task.instruction.take(maxInstructionCharacters),
                        dependsOn = task.dependsOn,
                        artifacts = result?.artifacts.orEmpty().take(32)
                    )
                },
                createdAtEpochMillis = createdAt,
                updatedAtEpochMillis = now,
                lastErrorCode = errorCode,
                planningPolicyVersion = ORION_MASTER_PLANNING_POLICY_VERSION,
                decisions = resumeFrom?.decisions.orEmpty()
            )
            val saved = runCatching { checkpointListener?.invoke(snapshot) ?: true }.getOrDefault(false)
            checkpointHealthy = checkpointHealthy && saved
            return saved
        }
        val planDeadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maxPlanDurationMillis)
        if (!emitCheckpoint(OrionMissionState.RUNNING)) {
            collaborationSession.close()
            return rejected("mission_checkpoint_persistence_failed")
        }

        while (pending.isNotEmpty()) {
            if (cancellationToken.isCancellationRequested) {
                pending.forEach { task ->
                    results[task.id] = OrionAgentTaskResult(
                        taskId = task.id, agentId = task.agentId,
                        state = OrionAgentTaskState.SKIPPED, content = "",
                        attempts = 0, errorCode = "mission_cancelled"
                    )
                }
                pending.clear()
                break
            }
            if (!checkpointHealthy) {
                pending.forEach { task ->
                    results[task.id] = OrionAgentTaskResult(
                        taskId = task.id, agentId = task.agentId,
                        state = OrionAgentTaskState.FAILED, content = "",
                        attempts = 0, errorCode = "mission_checkpoint_persistence_failed"
                    )
                }
                pending.clear()
                break
            }
            if (System.nanoTime() >= planDeadlineNanos) {
                pending.forEach { task ->
                    results[task.id] = OrionAgentTaskResult(
                        taskId = task.id,
                        agentId = task.agentId,
                        state = OrionAgentTaskState.SKIPPED,
                        content = "",
                        attempts = 0,
                        errorCode = "plan_execution_timeout"
                    )
                }
                pending.clear()
                break
            }
            val readyCandidates = pending.filter { task -> task.dependsOn.all { it in results } }
            if (readyCandidates.isEmpty()) {
                collaborationSession.close()
                return rejected("cyclic_or_unresolvable_dependencies")
            }

            // HARMONIA is the synthesis coordinator. When it is independently
            // ready alongside other specialists, defer it to the next layer so
            // their completed RESULT messages are available before its inbox is
            // read. Explicit dependencies still govern plans where HARMONIA is
            // intentionally an upstream prerequisite.
            val ready = (if (
                readyCandidates.any { it.agentId == "harmonia" } &&
                readyCandidates.any { it.agentId != "harmonia" }
            ) {
                readyCandidates.filterNot { it.agentId == "harmonia" }
            } else {
                readyCandidates
            }).take(1)
            // Select exactly one task per CORE cycle. Do not mark queued siblings
            // RUNNING before their own turn; the next loop re-evaluates readiness
            // against the just-persisted result of this task.
            pending.removeAll(ready.toSet())

            val executable = mutableListOf<Pair<OrionAgentTask, Map<String, OrionAgentTaskResult>>>()
            for (task in ready) {
                val dependencyResults = task.dependsOn.associateWith { results.getValue(it) }
                if (dependencyResults.values.any { it.state != OrionAgentTaskState.SUCCESS }) {
                    results[task.id] = OrionAgentTaskResult(
                        taskId = task.id,
                        agentId = task.agentId,
                        state = OrionAgentTaskState.SKIPPED,
                        content = "",
                        attempts = 0,
                        errorCode = "dependency_failed"
                    )
                    if (!emitCheckpoint(OrionMissionState.RUNNING, "dependency_failed")) {
                        collaborationSession.close()
                        return rejected("mission_checkpoint_persistence_failed")
                    }
                } else {
                    executable += task to dependencyResults
                }
            }

            if (executable.isEmpty()) continue
            runningTaskIds += executable.map { it.first.id }
            if (!emitCheckpoint(OrionMissionState.RUNNING)) {
                collaborationSession.close()
                return rejected("mission_checkpoint_persistence_failed")
            }
            val initialAttemptsByTask = executable.associate { (task, _) ->
                task.id to (resumeFrom?.tasks?.firstOrNull { it.taskId == task.id }?.let { stored ->
                    if (stored.state == OrionMissionTaskState.RUNNING ||
                        stored.state == OrionMissionTaskState.NEEDS_CONFIRMATION
                    ) maxOf(stored.attempts, 1) else stored.attempts
                } ?: 0)
            }
            // One worker preserves deterministic sequential hand-offs and bounds
            // CPU/RAM pressure on low-memory Android devices.
            val pool = Executors.newSingleThreadExecutor()
            try {
                val futures = executable.map { (task, dependencies) ->
                    pool.submit(Callable {
                        val allowedRecipients = tasks
                            .filter { task.id in it.dependsOn }
                            .map { it.agentId }
                            .toSet()
                        val harmoniaTask = tasks.firstOrNull { it.agentId == "harmonia" }
                        // Incoming messages are scoped to the current task's declared
                        // dependencies. HARMONIA with no explicit dependencies is the
                        // sole exception: it receives results from every peer task.
                        val allowedIncomingTaskIds = when {
                            task.agentId == "harmonia" && harmoniaTask?.dependsOn?.isEmpty() == true ->
                                tasks.filter { it.agentId != "harmonia" }.map { it.id }.toSet()
                            else -> task.dependsOn
                        }
                        // An explicit dependency list is an allowlist. Only when
                        // HARMONIA has no declared dependencies does CORE treat it
                        // as the final synthesis stage for all non-HARMONIA tasks.
                        val harmoniaMayReceiveResults = harmoniaTask != null &&
                            (harmoniaTask.dependsOn.isEmpty() || task.id in harmoniaTask.dependsOn)
                        val allowedByKind = mapOf(
                            OrionAgentMessageKind.KNOWLEDGE to allowedRecipients,
                            OrionAgentMessageKind.QUESTION to allowedRecipients,
                            OrionAgentMessageKind.PROGRESS to allowedRecipients,
                            OrionAgentMessageKind.BLOCKER to allowedRecipients,
                            OrionAgentMessageKind.RESULT to (
                                allowedRecipients + if (harmoniaMayReceiveResults) setOf("harmonia") else emptySet()
                            )
                        )
                        executeTask(
                            originalRequest,
                            task,
                            dependencies,
                            collaborationSession,
                            allowedByKind,
                            allowedIncomingTaskIds,
                            conversation.takeLast(12).map { it.copy(content = it.content.take(2_000)) },
                            initialAttempts = initialAttemptsByTask.getValue(task.id),
                            cancellationToken = cancellationToken,
                            attemptLimit = if (checkpointListener != null) {
                                (initialAttemptsByTask.getValue(task.id) + 1).coerceAtMost(maxAttempts)
                            } else maxAttempts
                        )
                    })
                }
                futures.forEachIndexed { index, future ->
                    val task = executable[index].first
                    val remainingPlanNanos = planDeadlineNanos - System.nanoTime()
                    val taskBudgetNanos = minOf(
                        TimeUnit.MILLISECONDS.toNanos(maxTaskDurationMillis),
                        remainingPlanNanos
                    )
                    val taskResult = try {
                        if (taskBudgetNanos <= 0L) throw TimeoutException()
                        val taskDeadline = System.nanoTime() + taskBudgetNanos
                        var completedResult: OrionAgentTaskResult? = null
                        while (completedResult == null) {
                            if (cancellationToken.isCancellationRequested) {
                                futures.forEach { it.cancel(true) }
                                throw CancellationException("mission_cancelled")
                            }
                            val remaining = taskDeadline - System.nanoTime()
                            if (remaining <= 0L) throw TimeoutException()
                            try {
                                completedResult = future.get(
                                    minOf(remaining, TimeUnit.MILLISECONDS.toNanos(50)),
                                    TimeUnit.NANOSECONDS
                                )
                            } catch (_: TimeoutException) {
                                // Poll the shared cancellation signal while specialists are active.
                            }
                        }
                        completedResult ?: throw IllegalStateException("Specialist future completed without a result.")
                    } catch (_: CancellationException) {
                        OrionAgentTaskResult(
                            taskId = task.id,
                            agentId = task.agentId,
                            state = OrionAgentTaskState.FAILED,
                            content = "",
                            attempts = (initialAttemptsByTask.getValue(task.id) + 1).coerceAtMost(maxAttempts),
                            retryable = initialAttemptsByTask.getValue(task.id) + 1 < maxAttempts,
                            errorCode = "mission_cancelled_outcome_unknown"
                        )
                    } catch (_: TimeoutException) {
                        // A specialist must never hold the CORE orchestration thread indefinitely.
                        future.cancel(true)
                        OrionAgentTaskResult(
                            taskId = task.id,
                            agentId = task.agentId,
                            state = OrionAgentTaskState.FAILED,
                            content = "",
                            attempts = (initialAttemptsByTask.getValue(task.id) + 1).coerceAtMost(maxAttempts),
                            retryable = initialAttemptsByTask.getValue(task.id) + 1 < maxAttempts,
                            errorCode = if (System.nanoTime() >= planDeadlineNanos) {
                                "plan_execution_timeout"
                            } else {
                                "agent_execution_timeout"
                            }
                        )
                    } catch (_: InterruptedException) {
                        future.cancel(true)
                        Thread.currentThread().interrupt()
                        OrionAgentTaskResult(
                            taskId = task.id,
                            agentId = task.agentId,
                            state = OrionAgentTaskState.FAILED,
                            content = "",
                            attempts = (initialAttemptsByTask.getValue(task.id) + 1).coerceAtMost(maxAttempts),
                            retryable = initialAttemptsByTask.getValue(task.id) + 1 < maxAttempts,
                            errorCode = "execution_interrupted"
                        )
                    } catch (_: ExecutionException) {
                        OrionAgentTaskResult(
                            taskId = task.id,
                            agentId = task.agentId,
                            state = OrionAgentTaskState.FAILED,
                            content = "",
                            attempts = (initialAttemptsByTask.getValue(task.id) + 1).coerceAtMost(maxAttempts),
                            retryable = initialAttemptsByTask.getValue(task.id) + 1 < maxAttempts,
                            errorCode = "agent_execution_failed"
                        )
                    }
                    results[task.id] = taskResult
                    runningTaskIds -= task.id
                    if (!emitCheckpoint(OrionMissionState.RUNNING, taskResult.errorCode)) {
                        futures.drop(index + 1).forEach { it.cancel(true) }
                        collaborationSession.close()
                        return rejected("mission_checkpoint_persistence_failed")
                    }
                    if (taskResult.state == OrionAgentTaskState.SUCCESS) {
                        executionOrder += task.id
                    }
                }
            } finally {
                pool.shutdownNow()
                val terminated = try {
                    pool.awaitTermination(500, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    false
                }
                // Never start another mission while a specialist that ignored
                // cancellation may still be doing work in the background.
                if (!terminated) nonCooperativeWorkerDetected = true
            }
        }

        val allSucceeded = results.size == tasks.size &&
            results.values.all { it.state == OrionAgentTaskState.SUCCESS }
        emitCheckpoint(
            when {
                cancellationToken.isCancellationRequested -> OrionMissionState.CANCELLED
                allSucceeded && checkpointHealthy -> OrionMissionState.COMPLETED
                else -> OrionMissionState.FAILED
            },
            when {
                cancellationToken.isCancellationRequested -> "mission_cancelled"
                allSucceeded && checkpointHealthy -> null
                !checkpointHealthy -> "mission_checkpoint_persistence_failed"
                cancellationToken.isCancellationRequested -> "mission_cancelled"
                else -> "one_or_more_tasks_failed"
            }
        )
        val missionSucceeded = allSucceeded && checkpointHealthy && !cancellationToken.isCancellationRequested
        val collaborationAudit = collaborationSession.auditSnapshot()
        collaborationSession.close()
        return OrionMasterAgentResult(
            success = missionSucceeded,
            taskResults = results.toMap(),
            executionOrder = executionOrder.toList(),
            errorCode = when {
                missionSucceeded -> null
                !checkpointHealthy -> "mission_checkpoint_persistence_failed"
                cancellationToken.isCancellationRequested -> "mission_cancelled"
                else -> "one_or_more_tasks_failed"
            },
            collaborationAudit = collaborationAudit,
            missionId = collaborationSession.missionId
        )
    }

    private fun executeTask(
        originalRequest: String,
        task: OrionAgentTask,
        dependencyResults: Map<String, OrionAgentTaskResult>,
        collaborationSession: OrionAgentCollaborationSession,
        allowedRecipientsByKind: Map<OrionAgentMessageKind, Set<String>>,
        allowedIncomingTaskIds: Set<String>,
        conversation: List<OrionConversationTurn>,
        initialAttempts: Int = 0,
        cancellationToken: OrionMissionCancellationToken,
        attemptLimit: Int = maxAttempts
    ): OrionAgentTaskResult {
        val agent = specialists.getValue(task.agentId)
        val boundedAttemptLimit = attemptLimit.coerceIn(1, maxAttempts)
        var attempts = initialAttempts.coerceIn(0, maxAttempts)
        var outcome: OrionAgentTaskOutcome? = null
        while (attempts < boundedAttemptLimit) {
            attempts++
            outcome = try {
                val inboxKnowledge = runCatching {
                    knowledgeInboxReader.read(task.agentId, task.instruction, limit = 8)
                }.getOrDefault(emptyList()).take(8)
                val collaborationContext = collaborationSession.contextFor(
                    task.agentId, task.id, allowedRecipientsByKind, allowedIncomingTaskIds
                )
                val collaborationKnowledge = collaborationContext?.receive(limit = 8).orEmpty().map { message ->
                    OrionKnowledgeItem(
                        title = "Message ${message.kind.name} de ${message.fromAgentId} — ${message.purpose}",
                        content = message.content,
                        source = "orion://iacs/${message.missionId}/${message.id}"
                    )
                }
                agent.execute(
                    OrionAgentTaskContext(
                        originalRequest = originalRequest,
                        task = task,
                        dependencyResults = dependencyResults,
                        collaboration = collaborationContext,
                        missionId = collaborationSession.missionId,
                        urgentKnowledgeRequester = urgentKnowledgeRequestRouter?.let { router ->
                            OrionUrgentKnowledgeRequester { query, domain, reason, critical, maxResults ->
                                router.request(
                                    requesterAgentId = task.agentId,
                                    missionId = collaborationSession.missionId,
                                    query = query,
                                    domain = domain,
                                    reason = reason,
                                    recipients = setOf(task.agentId),
                                    critical = critical,
                                    maxResults = maxResults
                                )
                            }
                        },
                        inboxKnowledge = (inboxKnowledge + collaborationKnowledge).take(16),
                        learningProgressRepository = learningProgressRepository,
                        conversation = conversation,
                        cancellationToken = cancellationToken
                    )
                )
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                OrionAgentTaskOutcome(false, "", retryable = false)
            } catch (_: Exception) {
                OrionAgentTaskOutcome(false, "", retryable = true)
            }
            // Cancellation is terminal for this attempt: never retry after cancellation
            // and never publish a late specialist success as mission success.
            if (cancellationToken.isCancellationRequested) {
                collaborationSession.discardPendingMessagesFromTask(task.id)
                return OrionAgentTaskResult(
                    taskId = task.id,
                    agentId = task.agentId,
                    state = OrionAgentTaskState.FAILED,
                    content = "",
                    attempts = attempts,
                    errorCode = "mission_cancelled_outcome_unknown",
                    retryable = attempts < maxAttempts
                )
            }
            if (outcome.success) break
            // Failed attempts must not leak messages into a retry or a later task.
            collaborationSession.discardPendingMessagesFromTask(task.id)
            if (!outcome.retryable) break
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
        if (!success) collaborationSession.discardPendingMessagesFromTask(task.id)
        if (success) {
            val peers = collaborationSession.participantIds() - task.agentId
            val receiver = when {
                "harmonia" in peers -> "harmonia"
                "conversation" in peers -> "conversation"
                else -> null
            }
            if (receiver != null) {
                collaborationSession.contextFor(
                    task.agentId, task.id, allowedRecipientsByKind, allowedIncomingTaskIds
                )?.send(
                    toAgentId = receiver,
                    kind = OrionAgentMessageKind.RESULT,
                    purpose = "completed-specialist-result",
                    content = validOutput.orEmpty().take(1_500)
                )
            }
        }
        return OrionAgentTaskResult(
            taskId = task.id,
            agentId = task.agentId,
            state = if (success) OrionAgentTaskState.SUCCESS else OrionAgentTaskState.FAILED,
            content = if (success) validOutput.orEmpty() else "",
            attempts = attempts,
            errorCode = if (success) null else when {
                outcome?.success == true && !validArtifacts -> "invalid_agent_artifacts"
                outcome?.success == true -> "invalid_agent_output"
                outcome?.retryable == true && attempts >= maxAttempts -> "retry_limit_reached"
                outcome?.retryable == true -> "retry_pending_confirmation"
                else -> "agent_execution_failed"
            },
            artifacts = if (success) artifacts.toList() else emptyList(),
            knowledgeGap = outcome?.knowledgeGap,
            retryable = outcome?.retryable == true && attempts < maxAttempts
        )
    }

    private fun canRetryStoredTask(task: OrionMissionTaskCheckpoint): Boolean =
        task.attempts < maxAttempts && (
            task.retryable || task.state in setOf(
                OrionMissionTaskState.RUNNING,
                OrionMissionTaskState.NEEDS_CONFIRMATION
            )
        )

    private fun rejected(code: String) = OrionMasterAgentResult(
        success = false,
        taskResults = emptyMap(),
        executionOrder = emptyList(),
        errorCode = code
    )
}
