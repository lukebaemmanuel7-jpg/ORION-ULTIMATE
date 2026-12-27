package com.orion.assistant

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import com.orion.assistant.core.OrionAgentTaskStatus

/**
 * Durable, sequential execution for the encrypted specialist queue.
 *
 * The encrypted CORE store is the source of truth. WorkManager is only the
 * wake-up/restart mechanism; it must never be treated as proof that a task ran.
 */
class OrionAgentWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {
    override fun doWork(): Result {
        val app = applicationContext as? OrionApplication
            ?: return Result.failure(output("runtime_unavailable"))

        return try {
            val beforeRun = app.agentRuntime.taskStore.snapshot().associateBy { it.id }
            val result = app.agentRuntime.orchestrator.runNext()
            var qaOutcome: String? = null
            if (result?.status == OrionAgentTaskStatus.COMPLETED) {
                val completed = app.agentRuntime.taskStore.snapshot()
                    .firstOrNull { it.id == result.taskId }
                if (completed != null &&
                    com.orion.assistant.core.OrionAgentOrganization.agent(completed.agentId)?.teamId == "qa-01"
                ) {
                    val review = com.orion.assistant.core.OrionQaVerdictProtocol.parse(result.output)
                    if (review == null) {
                        // A completed QA task without a valid structured verdict is not approval.
                        // Fail closed: suspend the reviewed deliverable and preserve its output.
                        val sourceId = completed.parentTaskId
                        qaOutcome = if (sourceId != null &&
                            app.agentRuntime.taskStore.suspendCompleted(sourceId, "qa_verdict_invalid")
                        ) "invalid_verdict_source_suspended" else "invalid_verdict_suspension_not_applied"
                    } else {
                        qaOutcome = review.verdict.name.lowercase()
                    }
                    if (review?.verdict == com.orion.assistant.core.OrionQaVerdict.NEEDS_WORK) {
                        val reviewedTaskId = completed.parentTaskId.orEmpty()
                        // One deterministic correction pass at most; its own QA review
                        // is queued after completion, but cannot create another correction.
                        qaOutcome = when {
                            reviewedTaskId.startsWith("fix-") -> "needs_work_limit_reached"
                            app.agentRuntime.enqueueCorrection(completed, review) -> "needs_work_correction_queued"
                            else -> "needs_work_correction_not_queued"
                        }
                    }
                    if (review?.verdict == com.orion.assistant.core.OrionQaVerdict.BLOCKED) {
                        val sourceId = completed.parentTaskId
                        qaOutcome = if (sourceId != null &&
                            app.agentRuntime.taskStore.suspendCompleted(sourceId, "qa_review_blocked")
                        ) "blocked_source_suspended" else "blocked_suspension_not_applied"
                    }
                }
                if (completed != null && !result.output.isNullOrBlank()) {
                    // A failed projection must not erase or retry an already committed task.
                    // The encrypted task journal remains authoritative; memory is auxiliary.
                    app.rememberCompletedTask(completed)
                    val role = com.orion.assistant.core.OrionAgentOrganization.agent(completed.agentId)
                    // Every non-QA deliverable is reviewed, including a department lead's
                    // direct result when the lead did not need to delegate child tasks.
                    // Waiting parent missions are reviewed later, after their children settle.
                    if (role != null && role.teamId != "qa-01") {
                        val queued = app.agentRuntime.enqueueIndependentQaReview(completed, result.output)
                        if (!queued) return retryOrFail("qa_review_enqueue_failed")
                    }
                }
            }

            val snapshot = app.agentRuntime.taskStore.snapshot()
            // A child completion can also finish one or more waiting parent missions.
            // Queue independent QA for those newly completed aggregate deliverables.
            val completedParents = snapshot.filter { current ->
                current.status == OrionAgentTaskStatus.COMPLETED &&
                    beforeRun[current.id]?.status == OrionAgentTaskStatus.WAITING_CHILDREN
            }
            completedParents.forEach { parent ->
                app.rememberCompletedTask(parent)
                val role = com.orion.assistant.core.OrionAgentOrganization.agent(parent.agentId)
                if (role != null && role.teamId != "qa-01" && !parent.output.isNullOrBlank()) {
                    if (!app.agentRuntime.enqueueIndependentQaReview(parent, parent.output)) {
                        return retryOrFail("mission_qa_enqueue_failed")
                    }
                }
            }
            // Parent QA tasks are enqueued after the first snapshot; refresh the
            // durable queue view so the final QA task cannot be stranded until an
            // unrelated future submission.
            // Reconcile the durable journal after interruption: a deliverable may
            // have reached COMPLETED just before the process stopped, before its
            // independent QA task was enqueued. Stable QA IDs make this sweep idempotent.
            val qaReconciliationSnapshot = app.agentRuntime.taskStore.snapshot()
            qaReconciliationSnapshot.filter { candidate ->
                candidate.status == OrionAgentTaskStatus.COMPLETED && !candidate.output.isNullOrBlank() &&
                    com.orion.assistant.core.OrionAgentOrganization.agent(candidate.agentId)?.teamId != "qa-01"
            }.forEach { candidate ->
                if (!app.agentRuntime.enqueueIndependentQaReview(candidate, candidate.output.orEmpty())) {
                    return retryOrFail("qa_review_reconcile_failed")
                }
            }
            val finalSnapshot = app.agentRuntime.taskStore.snapshot()
            val moreQueued = finalSnapshot.any { it.status == OrionAgentTaskStatus.QUEUED }
            val stillRunning = finalSnapshot.any { it.status == OrionAgentTaskStatus.RUNNING }

            // A task left RUNNING after a process/storage failure must not be
            // silently reported as a healthy, drained queue. Schedule a wake-up
            // after the store's recovery lease instead of burning immediate retries.
            if (stillRunning && result == null) {
                // The encrypted store recovers RUNNING tasks after its 10-minute
                // lease. A bounded immediate retry could exhaust before that lease
                // expires, leaving no future worker to perform recovery.
                OrionAgentWorkScheduler.appendRecovery(applicationContext)
                return Result.success(output("task_recovery_scheduled"))
            }
            if (moreQueued) OrionAgentWorkScheduler.append(applicationContext)
            Result.success(output(
                qaOutcome ?: if (result == null) "queue_empty" else result.status.name.lowercase(),
                result?.taskId
            ))
        } catch (_: Exception) {
            retryOrFail("worker_execution_error")
        }
    }

    private fun retryOrFail(code: String): Result =
        if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
            Result.retry()
        } else {
            Result.failure(output(code))
        }

    private fun output(code: String, taskId: String? = null): Data =
        Data.Builder()
            .putString("orion_worker_status", code)
            .putString("task_id", taskId)
            .putInt("attempt", runAttemptCount)
            .build()

    private companion object {
        const val MAX_RETRY_ATTEMPTS = 4
    }
}

object OrionAgentWorkScheduler {
    private const val UNIQUE_WORK_NAME = "orion-agent-task-queue"

    private fun request(initialDelayMillis: Long = 0L) =
        OneTimeWorkRequestBuilder<OrionAgentWorker>()
        .apply {
            if (initialDelayMillis > 0L) setInitialDelay(initialDelayMillis, TimeUnit.MILLISECONDS)
        }
        .setConstraints(
            Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresStorageNotLow(true)
                .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                .build()
        )
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .addTag(UNIQUE_WORK_NAME)
        .build()

    /** Append a wake-up so submissions racing with a running worker cannot be lost. */
    fun schedule(context: Context) {
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request()
        )
    }

    /** Called by a running worker to append the next sequential queue pass. */
    internal fun append(context: Context) {
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request()
        )
    }

    /**
     * Wake after the encrypted store's 10-minute RUNNING lease so interrupted
     * work can be recovered even after WorkManager's bounded retry budget.
     */
    internal fun appendRecovery(context: Context) {
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE,
            request(RECOVERY_WAKE_DELAY_MILLIS)
        )
    }

    private const val RECOVERY_WAKE_DELAY_MILLIS = 11L * 60L * 1000L
}
