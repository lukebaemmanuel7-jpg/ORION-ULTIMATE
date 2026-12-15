package com.orion.assistant

import android.app.Application
import com.orion.assistant.core.OrionModelCandidate
import com.orion.assistant.core.OrionModelGatewayRouter
import com.orion.assistant.core.OrionModelRequirements
import com.orion.assistant.core.MemoryDomain
import com.orion.assistant.core.MemoryRecord
import com.orion.assistant.core.MemorySearchRequest
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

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
    lateinit var structuredMemoryRepository: AndroidEncryptedOrionMemoryRepository
        private set
    lateinit var missionJournal: AndroidEncryptedOrionMissionJournal
        private set

    /**
     * Persist only a completed, bounded task deliverable into the existing encrypted
     * TASK partition. The encrypted agent journal remains the execution authority;
     * this is an idempotent searchable projection, never a copy of prompts or errors.
     */
    fun rememberCompletedTask(task: com.orion.assistant.core.OrionPersistedAgentTask): Boolean {
        if (task.status != com.orion.assistant.core.OrionAgentTaskStatus.COMPLETED ||
            task.title.isBlank() || task.title.length > 300 ||
            task.output.isNullOrBlank() || task.output.length > MAX_TASK_MEMORY_CONTENT ||
            task.createdAtEpochMillis <= 0L ||
            task.updatedAtEpochMillis < task.createdAtEpochMillis
        ) return false

        val category = "agent-deliverable"
        val subject = task.title.trim()
        val content = task.output.trim()
        val normalized = Normalizer.normalize(
            "$category|$subject|$content".lowercase(Locale.ROOT),
            Normalizer.Form.NFD
        ).replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ").trim()
        val fingerprint = sha256(normalized)
        val id = sha256("${MemoryDomain.TASK.name}|$fingerprint").take(32)
        val record = MemoryRecord(
            id = id,
            domain = MemoryDomain.TASK,
            category = category,
            subject = subject,
            content = content,
            source = "orion://agent-tasks/${task.id}",
            tags = setOf("team:${task.teamId.take(40)}", "agent:${task.agentId.take(40)}"),
            createdAtEpochMillis = task.createdAtEpochMillis,
            updatedAtEpochMillis = task.updatedAtEpochMillis,
            importance = 60,
            fingerprint = fingerprint
        )
        return runCatching { structuredMemoryRepository.upsert(record) }.getOrDefault(false)
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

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

    private companion object {
        const val MAX_TASK_MEMORY_CONTENT = 10_000
    }
}
