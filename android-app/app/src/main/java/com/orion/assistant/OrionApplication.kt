package com.orion.assistant

import android.app.Application
import com.orion.assistant.core.OrionModelCandidate
import com.orion.assistant.core.OrionModelGatewayRouter
import com.orion.assistant.core.OrionModelRequirements
import com.orion.assistant.core.OrionGitHubAuthorizationPolicy
import com.orion.assistant.core.OrionGitHubToolGateway
import com.orion.assistant.core.MemoryDomain
import com.orion.assistant.core.MemorySearchRequest

/**
 * Process-level composition root shared by the foreground UI and WorkManager.
 * The same CORE model router and encrypted task journal survive Activity teardown.
 */
class OrionApplication : Application() {
    lateinit var modelRouter: OrionModelGatewayRouter
        private set
    lateinit var heavyTaskCoordinator: com.orion.assistant.core.OrionHeavyTaskCoordinator
        private set
    lateinit var coordinatedModelGateway: com.orion.assistant.core.OrionModelGateway
        private set
    lateinit var nativeGgufModelGateway: NativeGgufModelGateway
        private set
    lateinit var agentRuntime: AndroidOrionAgentRuntime
        private set
    lateinit var structuredMemoryRepository: AndroidEncryptedOrionMemoryRepository
        private set
    lateinit var missionJournal: AndroidEncryptedOrionMissionJournal
        private set
    lateinit var githubCredentials: AndroidKeystoreGitHubCredentialProvider
        private set
    lateinit var githubApprovals: AndroidHumanGitHubApprovalStore
        private set
    lateinit var githubAudit: AndroidFileGitHubAuditSink
        private set
    lateinit var githubWriteAttempts: AndroidGitHubWriteAttemptLedger
        private set
    lateinit var githubAuditFile: java.io.File
        private set
    internal lateinit var githubGateway: OrionGitHubToolGateway
        private set

    /** Idempotent searchable projection; the encrypted task journal remains authoritative. */
    fun rememberCompletedTask(task: com.orion.assistant.core.OrionPersistedAgentTask): Boolean {
        val record = com.orion.assistant.core.OrionAgentTaskMemoryProjection.project(task) ?: return false
        return runCatching { structuredMemoryRepository.upsert(record) }.getOrDefault(false)
    }

    /**
     * Reconcile auxiliary TASK projections from both active and archived encrypted
     * task journals. Safe to repeat after a crash or any state transition.
     */
    fun reconcileCompletedTaskMemoryProjections(): Boolean {
        val tasks = agentRuntime.taskStore.snapshot() +
            agentRuntime.taskStore.archivedSnapshot(512)
        val current = structuredMemoryRepository.snapshotRecords(MemoryDomain.TASK)
        val plan = com.orion.assistant.core.OrionAgentTaskMemoryReconciler.plan(tasks, current)
        return structuredMemoryRepository.applyTaskProjectionReconciliation(
            plan.removeIds, plan.upsertRecords
        )
    }

    override fun onCreate() {
        super.onCreate()
        val securePrefs = AndroidEncryptedOrionPreferences(
            java.io.File(filesDir, "data/preferences/settings.enc")
        )
        val dataDirectory = java.io.File(filesDir, "data")
        structuredMemoryRepository = AndroidEncryptedOrionMemoryRepository(
            encryptedJournal = java.io.File(dataDirectory, "memory/facts.enc"),
            legacyPlainJournal = java.io.File(dataDirectory, "memory/facts.tsv"),
            legacySimpleMemoryJournal = java.io.File(dataDirectory, "memory/memory.tsv")
        )
        missionJournal = AndroidEncryptedOrionMissionJournal(java.io.File(dataDirectory, "missions"))
        githubCredentials = AndroidKeystoreGitHubCredentialProvider(applicationContext)
        githubApprovals = AndroidHumanGitHubApprovalStore(applicationContext)
        githubAudit = AndroidFileGitHubAuditSink(applicationContext)
        githubAuditFile = java.io.File(filesDir, "orion-github-audit.jsonl")
        githubWriteAttempts = AndroidGitHubWriteAttemptLedger(applicationContext)
        githubGateway = OrionGitHubToolGateway(
            backend = AndroidGitHubRestBackend(githubCredentials, githubWriteAttempts),
            policy = OrionGitHubAuthorizationPolicy(),
            audit = githubAudit,
            approvalVerifier = githubApprovals
        )
        val runtimeProbe = AndroidOrionRuntimeProbe(applicationContext)
        nativeGgufModelGateway = NativeGgufModelGateway(applicationContext)
        val localModelGateway = TermuxQwenModelGateway(
            bridgeTokenProvider = { securePrefs.getString("termux_bridge_token", null) }
        )
        modelRouter = OrionModelGatewayRouter(
            candidates = listOf(
                OrionModelCandidate(
                    id = "android-native-gguf",
                    gateway = nativeGgufModelGateway,
                    requirements = OrionModelRequirements(
                        minimumAvailableRamBytes = NativeGgufModelGateway.MIN_AVAILABLE_RAM_BYTES,
                        minimumCpuCores = 4,
                        requiredAbi = "arm64-v8a",
                        localOnly = true,
                        preferred = true
                    )
                ),
                OrionModelCandidate(
                    id = "termux-qwen-local",
                    gateway = localModelGateway,
                    requirements = OrionModelRequirements(
                        minimumAvailableRamBytes = 768L * 1024L * 1024L,
                        minimumCpuCores = 4,
                        requiredAbi = "arm64-v8a",
                        localOnly = true,
                        preferred = true
                    )
                )
            ),
            runtimeProfileProvider = { runtimeProbe.snapshot() }
        )
        heavyTaskCoordinator = com.orion.assistant.core.OrionHeavyTaskCoordinator()
        coordinatedModelGateway = com.orion.assistant.core.OrionCoordinatedModelGateway(
            modelRouter, heavyTaskCoordinator
        )
        agentRuntime = AndroidOrionAgentRuntime.create(
            context = applicationContext,
            gateway = coordinatedModelGateway,
            enabledAgentIds = com.orion.assistant.core.OrionAgentOrganization.roles().map { it.id }.toSet(),
            authorizationPolicy = { task ->
                com.orion.assistant.core.OrionAgentOrganization.agent(task.agentId)?.teamId == task.teamId
            },
            memoryContextProvider = { prompt ->
                structuredMemoryRepository.search(
                    MemorySearchRequest(query = prompt, domains = setOf(MemoryDomain.TASK), limit = 3)
                ).map { record ->
                    OrionKnowledgeItem(
                        title = "${record.category} — ${record.subject}",
                        content = record.content,
                        source = record.source.ifBlank { "shared-task-memory" }
                    )
                }
            }
        )
        runCatching {
            heavyTaskCoordinator.execute("memory.startup_reconcile") {
                reconcileCompletedTaskMemoryProjections()
            }
        }
    }

}
