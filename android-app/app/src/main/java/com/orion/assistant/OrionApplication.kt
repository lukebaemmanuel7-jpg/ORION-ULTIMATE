package com.orion.assistant

import android.app.Application
import com.orion.assistant.core.OrionModelCandidate
import com.orion.assistant.core.OrionModelGatewayRouter
import com.orion.assistant.core.OrionModelRequirements
import com.orion.assistant.core.OrionGitHubAuthorizationPolicy
import com.orion.assistant.core.OrionGitHubToolGateway

/**
 * Process-level composition root shared by the foreground UI and WorkManager.
 * The same CORE model router and encrypted task journal survive Activity teardown.
 */
class OrionApplication : Application() {
    lateinit var modelRouter: OrionModelGatewayRouter
        private set
    lateinit var nativeGgufModelGateway: NativeGgufModelGateway
        private set
    lateinit var agentRuntime: AndroidOrionAgentRuntime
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
    /** Host-composed gateway; deliberately not registered with agent providers. */
    internal lateinit var githubGateway: OrionGitHubToolGateway
        private set

    override fun onCreate() {
        super.onCreate()
        val securePrefs = AndroidEncryptedOrionPreferences(
            java.io.File(filesDir, "data/preferences/settings.enc")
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
        agentRuntime = AndroidOrionAgentRuntime.create(
            context = applicationContext,
            gateway = modelRouter,
            enabledAgentIds = com.orion.assistant.core.OrionAgentOrganization.roles().map { it.id }.toSet(),
            authorizationPolicy = { task ->
                com.orion.assistant.core.OrionAgentOrganization.agent(task.agentId)?.teamId == task.teamId
            }
        )
    }
}
