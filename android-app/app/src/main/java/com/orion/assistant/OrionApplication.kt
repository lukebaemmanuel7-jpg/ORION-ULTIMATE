package com.orion.assistant

import android.app.Application
import com.orion.assistant.core.OrionModelCandidate
import com.orion.assistant.core.OrionModelGatewayRouter
import com.orion.assistant.core.OrionModelRequirements
import com.orion.assistant.core.OrionGitHubAuthorizationPolicy
import com.orion.assistant.core.OrionGitHubToolGateway
import com.orion.assistant.core.MemoryDomain
import com.orion.assistant.core.MemorySearchRequest
import com.orion.assistant.core.MemoryWriteRequest
import com.orion.assistant.core.MemoryWriteResult
import com.orion.assistant.core.UniversalMemoryCoordinator

/**
 * Process-level composition root shared by the foreground UI and WorkManager.
 * The same CORE model router and encrypted task journal survive Activity teardown.
 */
class OrionApplication : Application() {
    private lateinit var securePrefs: AndroidEncryptedOrionPreferences
    lateinit var modelRouter: OrionModelGatewayRouter
        private set
    lateinit var nativeGgufModelGateway: NativeGgufModelGateway
        private set
    lateinit var agentRuntime: AndroidOrionAgentRuntime
        private set
    private lateinit var structuredMemoryRepository: AndroidEncryptedOrionMemoryRepository
    lateinit var memoryCoordinator: UniversalMemoryCoordinator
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

    /** Task memory is disabled by default and requires both a global opt-in and per-task approval. */
    fun rememberCompletedTask(
        task: com.orion.assistant.core.OrionPersistedAgentTask,
        explicitlyApproved: Boolean = false
    ): Boolean {
        if (!explicitlyApproved || !securePrefs.getBoolean("task_memory_enabled", false)) return false
        val record = com.orion.assistant.core.OrionAgentTaskMemoryProjection.project(task) ?: return false
        val result = memoryCoordinator.remember(
            MemoryWriteRequest(
                domain = MemoryDomain.TASK,
                category = record.category,
                subject = record.subject,
                content = record.content,
                source = record.source,
                tags = record.tags,
                importance = record.importance,
                explicitlyRequested = explicitlyApproved,
                nowEpochMillis = record.updatedAtEpochMillis
            )
        )
        return result is MemoryWriteResult.Stored
    }

    private fun setMemorySetting(name: String, enabled: Boolean, explicitlyConfirmed: Boolean): Boolean {
        if (!explicitlyConfirmed) return false
        return runCatching { securePrefs.putBoolean(name, enabled); true }.getOrDefault(false)
    }

    fun setTaskMemoryEnabled(enabled: Boolean, explicitlyConfirmed: Boolean): Boolean =
        setMemorySetting("task_memory_enabled", enabled, explicitlyConfirmed)

    fun setPersonalMemoryEnabled(enabled: Boolean, explicitlyConfirmed: Boolean): Boolean =
        setMemorySetting("personal_memory_enabled", enabled, explicitlyConfirmed)

    fun setConversationMemoryEnabled(enabled: Boolean, explicitlyConfirmed: Boolean): Boolean =
        setMemorySetting("conversation_memory_enabled", enabled, explicitlyConfirmed)

    fun setKnowledgeAutoSaveEnabled(enabled: Boolean, explicitlyConfirmed: Boolean): Boolean =
        setMemorySetting("knowledge_autosave_enabled", enabled, explicitlyConfirmed)

    fun setDocumentAutoSaveEnabled(enabled: Boolean, explicitlyConfirmed: Boolean): Boolean =
        setMemorySetting("document_autosave_enabled", enabled, explicitlyConfirmed)

    fun rememberMemory(request: MemoryWriteRequest): MemoryWriteResult = memoryCoordinator.remember(request)

    fun searchMemory(request: MemorySearchRequest) = memoryCoordinator.search(request)

    fun countMemory(domain: MemoryDomain? = null): Long = memoryCoordinator.count(domain)

    fun deleteMemory(id: String, explicitlyConfirmed: Boolean): Boolean =
        memoryCoordinator.delete(id, explicitlyConfirmed)

    fun deleteMemoryDomain(domain: MemoryDomain, explicitlyConfirmed: Boolean): Int =
        memoryCoordinator.deleteDomain(domain, explicitlyConfirmed)

    fun legacyMemoryMigrationStatus(): String = structuredMemoryRepository.legacyMigrationStatus()

    fun migrateLegacyMemory(explicitlyApproved: Boolean): String =
        structuredMemoryRepository.migrateLegacyMemory(explicitlyApproved)

    fun purgeLegacyMemorySources(explicitlyApproved: Boolean): Boolean =
        structuredMemoryRepository.purgeLegacyPlaintextSources(explicitlyApproved)

    override fun onCreate() {
        super.onCreate()
        securePrefs = AndroidEncryptedOrionPreferences(
            java.io.File(filesDir, "data/preferences/settings.enc")
        )
        val dataDirectory = java.io.File(filesDir, "data")
        structuredMemoryRepository = AndroidEncryptedOrionMemoryRepository(
            encryptedJournal = java.io.File(dataDirectory, "memory/facts.enc"),
            legacyPlainJournal = java.io.File(dataDirectory, "memory/facts.tsv"),
            legacySimpleMemoryJournal = java.io.File(dataDirectory, "memory/memory.tsv")
        )
        memoryCoordinator = UniversalMemoryCoordinator(
            repository = structuredMemoryRepository,
            personalMemoryEnabled = { securePrefs.getBoolean("personal_memory_enabled", false) },
            conversationMemoryEnabled = { securePrefs.getBoolean("conversation_memory_enabled", false) },
            taskMemoryEnabled = { securePrefs.getBoolean("task_memory_enabled", false) },
            knowledgeAutoSaveEnabled = { securePrefs.getBoolean("knowledge_autosave_enabled", false) },
            documentAutoSaveEnabled = { securePrefs.getBoolean("document_autosave_enabled", false) }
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
                memoryCoordinator.search(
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

}
