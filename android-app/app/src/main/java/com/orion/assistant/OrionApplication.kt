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
    // Memory callbacks run on the main thread; native unload may wait for an active decode.
    private val modelMaintenanceExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "orion-model-maintenance").apply { isDaemon = true }
    }
    lateinit var modelRouter: OrionModelGatewayRouter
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
        agentRuntime = AndroidOrionAgentRuntime.create(
            context = applicationContext,
            gateway = modelRouter,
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
    }

    /**
     * Native inference is process-scoped and may also serve WorkManager tasks.
     * Release its model only when Android reports that the process is backgrounded
     * or under memory pressure; NativeGgufModelGateway serializes unload with inference.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::nativeGgufModelGateway.isInitialized &&
            (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        ) {
            modelMaintenanceExecutor.execute { nativeGgufModelGateway.unload() }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::nativeGgufModelGateway.isInitialized) {
            modelMaintenanceExecutor.execute { nativeGgufModelGateway.unload() }
        }
    }

}
