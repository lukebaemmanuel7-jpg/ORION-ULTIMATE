package com.orion.assistant.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/**
 * Deterministic, bounded projection of completed agent outputs into the shared TASK
 * memory partition. The encrypted task store remains the execution source of truth.
 */
object OrionAgentTaskMemoryProjection {
    private const val CATEGORY = "agent-deliverable"
    private const val MAX_CONTENT = 10_000

    fun project(task: OrionPersistedAgentTask): MemoryRecord? {
        if (task.status != OrionAgentTaskStatus.COMPLETED ||
            task.title.isBlank() || task.title.length > 300 ||
            task.output.isNullOrBlank() || task.output.length > MAX_CONTENT ||
            task.createdAtEpochMillis <= 0L ||
            task.updatedAtEpochMillis < task.createdAtEpochMillis ||
            task.id.isBlank() || task.id.length > 128 ||
            task.teamId.isBlank() || task.agentId.isBlank() ||
            task.teamId == "qa-01" || task.agentId == "qa.core"
        ) return null

        // Include the durable task identity in the subject so two different
        // missions with identical titles and outputs cannot overwrite one another.
        val subject = "${task.title.trim().take(160)} [${task.id}]"
        val content = task.output.trim()
        val normalized = Normalizer.normalize(
            "$CATEGORY|$subject|$content".lowercase(Locale.ROOT),
            Normalizer.Form.NFD
        ).replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ").trim()
        val fingerprint = sha256(normalized)
        return MemoryRecord(
            id = sha256("${MemoryDomain.TASK.name}|$fingerprint").take(32),
            domain = MemoryDomain.TASK,
            category = CATEGORY,
            subject = subject,
            content = content,
            source = "orion://agent-tasks/${task.id}",
            tags = setOf("team:${task.teamId.take(40)}", "agent:${task.agentId.take(40)}"),
            createdAtEpochMillis = task.createdAtEpochMillis,
            updatedAtEpochMillis = task.updatedAtEpochMillis,
            importance = 60,
            fingerprint = fingerprint
        )
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}


/** Idempotent repair plan for the searchable TASK projection of the task journal. */
data class OrionAgentTaskMemoryReconciliationPlan(
    val removeIds: List<String>,
    val upsertRecords: List<MemoryRecord>
)

object OrionAgentTaskMemoryReconciler {
    private const val PROJECTION_SOURCE_PREFIX = "orion://agent-tasks/"

    fun plan(
        tasks: Collection<OrionPersistedAgentTask>,
        currentRecords: Collection<MemoryRecord>
    ): OrionAgentTaskMemoryReconciliationPlan {
        val expected = tasks.mapNotNull(OrionAgentTaskMemoryProjection::project)
            .associateBy { it.id }
        val currentProjections = currentRecords.filter {
            it.domain == MemoryDomain.TASK &&
                it.category == "agent-deliverable" &&
                it.source.startsWith(PROJECTION_SOURCE_PREFIX)
        }.associateBy { it.id }

        val removeIds = currentProjections.keys
            .filterNot { it in expected }
            .sorted()
        val upserts = expected.values
            .filter { currentProjections[it.id] != it }
            .sortedBy { it.id }
        return OrionAgentTaskMemoryReconciliationPlan(removeIds, upserts)
    }
}
