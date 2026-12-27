package com.orion.assistant

import android.app.Application
import com.orion.assistant.core.OrionModelCandidate
import com.orion.assistant.core.OrionModelGatewayRouter
import com.orion.assistant.core.OrionModelRequirements
import com.orion.assistant.core.OrionGitHubAuthorizationPolicy
import com.orion.assistant.core.OrionGitHubToolGateway
import com.orion.assistant.core.MemoryDomain
import com.orion.assistant.core.MemorySearchRequest
import com.orion.assistant.core.OrionExternalEffectJournal
import com.orion.assistant.core.OrionExternalEffectAuthorizationVerifier
import com.orion.assistant.core.AndroidKeystoreExternalEffectJournalStore

/**
 * Process-level composition root shared by the foreground UI and WorkManager.
 * The same CORE model router and encrypted task journal survive Activity teardown.
 */
class OrionApplication : Application() {
    lateinit var modelRouter: OrionModelGatewayRouter
        private set
    /** Null means startup recovery failed; callers must block all external effects. */
    var externalEffectJournal: OrionExternalEffectJournal? = null
        private set
    var externalEffectJournalRecoveryRequired: Boolean = false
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
    lateinit var federationIdentityService: com.orion.assistant.core.AndroidOrionFederationIdentityService
        private set
    lateinit var federationBridgeTrust: AndroidTermuxBridgeTlsTrust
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

    /**
     * Build a revocation delivery adapter only after the host has provisioned
     * the exact trusted Termux endpoint and TLS trust policy. No default host,
     * certificate, or bridge token is guessed by the application.
     * Human approval capabilities remain process-local and are not backed up.
     */
    fun createFederationRevocationDeliveryCoordinator(
        allowedEndpointHost: String
    ): AndroidOrionFederationRevocationDeliveryCoordinator {
        check(federationBridgeTrust.isProvisioned()) {
            "Le pont Termux et son certificat TLS doivent être appairés explicitement."
        }
        return AndroidOrionFederationRevocationDeliveryCoordinator(
            identities = federationIdentityService,
            allowedEndpointHost = allowedEndpointHost,
            sslSocketFactory = federationBridgeTrust.sslSocketFactory(),
            bridgeTokenProvider = federationBridgeTrust.bridgeTokenProvider()
        )
    }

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
        federationBridgeTrust = AndroidTermuxBridgeTlsTrust(securePrefs)
        val dataDirectory = java.io.File(filesDir, "data")
        structuredMemoryRepository = AndroidEncryptedOrionMemoryRepository(
            encryptedJournal = java.io.File(dataDirectory, "memory/facts.enc"),
            legacyPlainJournal = java.io.File(dataDirectory, "memory/facts.tsv"),
            legacySimpleMemoryJournal = java.io.File(dataDirectory, "memory/memory.tsv")
        )
        missionJournal = AndroidEncryptedOrionMissionJournal(java.io.File(dataDirectory, "missions"))
        // Restore and validate the encrypted effect journal before composing agent runtime.
        // Authorization defaults to deny until an action-bound approval verifier is wired.
        try {
            val effectStore = AndroidKeystoreExternalEffectJournalStore(applicationContext)
            externalEffectJournal = OrionExternalEffectJournal(
                store = effectStore,
                authorizationVerifier = OrionExternalEffectAuthorizationVerifier { false }
            )
            externalEffectJournalRecoveryRequired = false
        } catch (_: Exception) {
            externalEffectJournal = null
            externalEffectJournalRecoveryRequired = true
        }
        githubCredentials = AndroidKeystoreGitHubCredentialProvider(applicationContext)
        // Facade construction is passive: it does not create keys or pair peers.
        federationIdentityService = com.orion.assistant.core.AndroidOrionFederationIdentityService(applicationContext)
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

}
