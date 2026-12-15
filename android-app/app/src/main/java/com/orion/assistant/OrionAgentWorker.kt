package com.orion.assistant

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import com.orion.assistant.core.OrionAgentTaskStatus

/**
 * Durable, sequential WorkManager execution for the encrypted specialist queue.
 * WorkManager owns process recreation; the encrypted task store owns task state.
 */
class OrionAgentWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {
    override fun doWork(): Result {
        val app = applicationContext as? OrionApplication ?: return Result.failure()
        return try {
            val result = app.agentRuntime.orchestrator.runNext()
            if (result?.status == OrionAgentTaskStatus.COMPLETED) {
                val completed = app.agentRuntime.taskStore.snapshot()
                    .firstOrNull { it.id == result.taskId }
                if (completed != null && !result.output.isNullOrBlank()) {
                    val role = com.orion.assistant.core.OrionAgentOrganization.agent(completed.agentId)
                    if (role?.level == com.orion.assistant.core.OrionAgentOrganizationLevel.SPECIALIST &&
                        role.teamId != "qa-01"
                    ) {
                        app.agentRuntime.enqueueIndependentQaReview(completed, result.output)
                    }
                }
            }
            val moreQueued = app.agentRuntime.taskStore.snapshot().any {
                it.status == OrionAgentTaskStatus.QUEUED
            }
            if (moreQueued) OrionAgentWorkScheduler.append(applicationContext)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

object OrionAgentWorkScheduler {
    private const val UNIQUE_WORK_NAME = "orion-agent-task-queue"

    private fun request() = OneTimeWorkRequestBuilder<OrionAgentWorker>()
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
}
