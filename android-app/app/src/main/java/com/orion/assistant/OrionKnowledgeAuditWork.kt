package com.orion.assistant

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.OneTimeWorkRequest
import androidx.work.Data
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.orion.assistant.core.OrionAgentPersonaCatalog
import com.orion.assistant.core.OrionKnowledgeGapStore
import com.orion.assistant.core.OrionCapabilityPermission
import com.orion.assistant.core.OrionKnowledgeRequest
import com.orion.assistant.core.OrionRepositoryKnowledgeInbox
import com.orion.assistant.core.OrionSeshatKnowledgeService
import com.orion.assistant.core.OrionUnifiedSearchEngine
import com.orion.assistant.core.OrionWeeklyKnowledgeAuditor
import java.io.File
import java.util.concurrent.TimeUnit

/** Weekly audit is local/evidence-only unless real pending requests exist. */
object OrionKnowledgeAuditScheduler {
    const val UNIQUE_WORK_NAME = "orion.seshat.weekly-knowledge-audit.v1"
    const val PERIOD_DAYS = 7L

    fun ensureScheduled(context: Context) {
        // The evidence audit is local and must still run without connectivity.
        // Only immediate knowledge acquisition requests require a network.
        val request = PeriodicWorkRequest.Builder(
            OrionKnowledgeAuditWorker::class.java,
            PERIOD_DAYS,
            TimeUnit.DAYS
        ).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun enqueueImmediate(context: Context) {
        val request = OneTimeWorkRequest.Builder(OrionKnowledgeAuditWorker::class.java)
            .setInputData(
                Data.Builder()
                    .putBoolean(OrionKnowledgeAuditWorker.INPUT_ACQUISITION_RETRY, true)
                    .build()
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "orion.seshat.manual-knowledge-audit.v1",
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}

class OrionKnowledgeAuditWorker(
    context: Context,
    parameters: WorkerParameters
) : Worker(context, parameters) {
    companion object {
        const val INPUT_ACQUISITION_RETRY = "acquisition_retry"
    }

    override fun doWork(): Result {
        val app = applicationContext as? OrionApplication ?: return Result.retry()
        return try {
            app.heavyTaskCoordinator.execute("knowledge.audit") { runKnowledgeAudit() }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun runKnowledgeAudit(): Result {
        val preferences = AndroidEncryptedOrionPreferences(
            File(applicationContext.filesDir, "data/preferences/settings.enc")
        )
        val gapStore: OrionKnowledgeGapStore = AndroidEncryptedOrionKnowledgeGapStore(preferences)

        return try {
            val dataDirectory = File(applicationContext.filesDir, "data")
            val repository = AndroidEncryptedOrionDataRepository(
                knowledgeJournal = File(dataDirectory, "knowledge/knowledge.enc"),
                historyJournal = File(dataDirectory, "conversations/history.enc"),
                legacyKnowledgeJournal = File(dataDirectory, "knowledge/knowledge.tsv"),
                legacyHistoryJournal = File(dataDirectory, "conversations/history.tsv")
            )
            val inbox = OrionRepositoryKnowledgeInbox(repository)
            val executableAndCataloguedAgents = OrionAgentPersonaCatalog.all()
                .filterNot { it.isMaster }
                .mapTo(mutableSetOf()) { it.id }
            // No evidence means no request, no search-engine construction and no network calls.
            OrionWeeklyKnowledgeAuditor(
                gapStore,
                knowledgeAlreadyInInbox = { agentId, query ->
                    inbox.read(agentId, query, limit = 5).isNotEmpty()
                }
            ).audit(executableAndCataloguedAgents)
            val hasMorePending = gapStore.pendingRequests(limit = 11).size > 10
            val pending = gapStore.pendingRequests(limit = 10).filter { request ->
                if (inbox.read(request.agentId, request.query, limit = 5).isNotEmpty()) {
                    gapStore.markFulfilled(request.requestId)
                    false
                } else true
            }
            if (pending.isEmpty()) {
                // The first batch may consist entirely of requests already
                // present in the recipient inbox. Do not strand later requests.
                return if (hasMorePending) Result.retry() else Result.success()
            }

            // Keep the weekly evidence audit offline-capable, but defer actual
            // acquisition to a connected one-time worker instead of losing the
            // pending requests until the next weekly cycle.
            if (!AndroidOrionCapabilityPermissionChecker(applicationContext)
                    .isGranted(OrionCapabilityPermission.NETWORK)
            ) {
                // The weekly audit schedules one connected retry. That retry must
                // back off instead of enqueueing itself forever on captive or
                // otherwise unvalidated networks.
                return if (inputData.getBoolean(INPUT_ACQUISITION_RETRY, false)) {
                    Result.retry()
                } else {
                    OrionKnowledgeAuditScheduler.enqueueImmediate(applicationContext)
                    Result.success()
                }
            }

            val search = OrionUnifiedSearchEngine(
                listOf(
                    WikipediaSearchProvider(),
                    DuckDuckGoInstantAnswerProvider(),
                    BingRssSearchProvider()
                )
            )
            try {
                val service = OrionSeshatKnowledgeService(
                    repository = repository,
                    searchProvider = search,
                    deliveryPort = inbox,
                    onlineSearchAllowed = {
                        AndroidOrionCapabilityPermissionChecker(applicationContext)
                            .isGranted(OrionCapabilityPermission.NETWORK)
                    }
                )
                var retryNeeded = false
                pending.forEach { request ->
                    val result = service.acquire(
                        OrionKnowledgeRequest(
                            requesterAgentId = request.agentId,
                            query = request.query,
                            domain = request.domain,
                            need = request.need,
                            priority = request.priority,
                            recipients = setOf(request.agentId),
                            maxResults = 5
                        )
                    )
                    val delivered = result.deliveredTo[request.agentId] ?: 0
                    if (result.items.isNotEmpty() && delivered == result.items.size) {
                        gapStore.markFulfilled(request.requestId)
                    } else if (
                        result.notes.any { it == "online_search_unavailable" || it == "local_repository_unavailable" } ||
                        result.items.isNotEmpty()
                    ) {
                        retryNeeded = true
                    }
                }
                if (retryNeeded) return Result.retry()
                if (hasMorePending) return Result.retry()
            } finally {
                search.close()
            }
            Result.success()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
