package com.orion.assistant.core

import com.fasterxml.jackson.databind.ObjectMapper

object OrionAgentDelegationProtocol {
    const val REQUEST_PREFIX = "ORION_DELEGATE_V1\n"
    const val RESPONSE_HEADER = "ORION_DELEGATION_V1\n"

    fun wrap(objective: String): String {
        require(objective.isNotBlank() && objective.length <= 12_000)
        return REQUEST_PREFIX + objective.trim()
    }
}

data class OrionAgentDelegationResult(
    val accepted: Boolean,
    val childTaskIds: List<String> = emptyList(),
    val errorCode: String? = null
)

/**
 * Converts a department/project lead's structured plan into an atomic batch of
 * direct-report tasks. It cannot assign outside the declared hierarchy.
 */
class OrionAgentHierarchyDispatcher(
    private val store: OrionAgentTaskStore,
    private val executor: OrionAgentExecutor,
    private val authorization: OrionAgentAuthorization,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    private val maxChildren: Int = 3
) {
    private val mapper = ObjectMapper()

    init { require(maxChildren in 1..3) }

    fun delegate(parent: OrionPersistedAgentTask, objective: String): OrionAgentDelegationResult {
        if (parent.status != OrionAgentTaskStatus.RUNNING ||
            !runCatching { authorization.isAllowed(parent) }.getOrDefault(false)
        ) return OrionAgentDelegationResult(false, errorCode = "parent_not_authorized")

        val directReports = OrionAgentOrganization.directReports(parent.agentId)
        if (directReports.isEmpty()) {
            return OrionAgentDelegationResult(false, errorCode = "agent_has_no_direct_reports")
        }
        if (objective.isBlank() || objective.length > 12_000) {
            return OrionAgentDelegationResult(false, errorCode = "invalid_delegation_objective")
        }

        // A process may stop after the atomic child batch is persisted but before
        // the parent enters WAITING_CHILDREN. Reuse that committed batch instead
        // of asking the planner again and creating duplicate work on recovery.
        val existingChildren = store.childrenOf(parent.id)
        if (existingChildren.isNotEmpty()) {
            val allowedIds = directReports.map { it.id }.toSet()
            val validExisting = existingChildren.size <= maxChildren &&
                existingChildren.map { it.agentId }.distinct().size == existingChildren.size &&
                existingChildren.all { child ->
                    child.parentTaskId == parent.id && child.agentId in allowedIds &&
                        OrionAgentOrganization.agent(child.agentId)?.teamId == child.teamId
                }
            return if (validExisting) {
                OrionAgentDelegationResult(true, existingChildren.map { it.id })
            } else {
                OrionAgentDelegationResult(false, errorCode = "delegation_existing_children_invalid")
            }
        }

        val allowed = directReports.joinToString("\n") {
            "- ${it.id}: ${it.responsibility}"
        }
        val prompt = """
            Tu es le responsable ${parent.agentId} de l'organisation ORION.
            Décompose l'objectif ci-dessous en 1 à $maxChildren missions indépendantes
            destinées EXCLUSIVEMENT à tes collaborateurs directs.
            Collaborateurs autorisés :
            $allowed

            Réponds uniquement avec l'en-tête ORION_DELEGATION_V1 puis un objet JSON :
            {"tasks":[{"agentId":"id autorisé","title":"titre bref","prompt":"mission précise"}]}
            N'ajoute aucun commentaire. N'invente pas d'identifiant. Si aucune délégation
            n'est nécessaire, réponds {"tasks":[]} après l'en-tête.
            OBJECTIF :
            $objective
        """.trimIndent()

        val raw = try {
            executor.execute(parent.agentId, prompt)
        } catch (_: Exception) {
            return OrionAgentDelegationResult(false, errorCode = "delegation_planning_failed")
        }
        if (raw.length > 16_384) {
            return OrionAgentDelegationResult(false, errorCode = "delegation_response_too_large")
        }
        if (!raw.startsWith(OrionAgentDelegationProtocol.RESPONSE_HEADER)) {
            return OrionAgentDelegationResult(false, errorCode = "delegation_format_invalid")
        }

        val root = runCatching {
            mapper.readTree(raw.removePrefix(OrionAgentDelegationProtocol.RESPONSE_HEADER).trim())
        }.getOrNull() ?: return OrionAgentDelegationResult(false, errorCode = "delegation_json_invalid")
        if (!root.isObject || root.fieldNames().asSequence().toSet() != setOf("tasks")) {
            return OrionAgentDelegationResult(false, errorCode = "delegation_schema_invalid")
        }
        val children = root.get("tasks")
        if (!children.isArray || children.size() > maxChildren) {
            return OrionAgentDelegationResult(false, errorCode = "delegation_fanout_exceeded")
        }
        if (children.size() == 0) return OrionAgentDelegationResult(true)

        val allowedIds = directReports.map { it.id }.toSet()
        val seen = mutableSetOf<String>()
        val now = nowEpochMillis()
        if (now <= 0L) return OrionAgentDelegationResult(false, errorCode = "invalid_clock")
        val tasks = mutableListOf<OrionPersistedAgentTask>()
        for (child in children) {
            if (!child.isObject ||
                child.fieldNames().asSequence().toSet() != setOf("agentId", "title", "prompt")
            ) return OrionAgentDelegationResult(false, errorCode = "delegation_child_schema_invalid")
            val agentId = child.get("agentId")?.takeIf { it.isTextual }?.asText()
                ?: return OrionAgentDelegationResult(false, errorCode = "delegation_agent_missing")
            val title = child.get("title")?.takeIf { it.isTextual }?.asText()
                ?: return OrionAgentDelegationResult(false, errorCode = "delegation_title_missing")
            val promptText = child.get("prompt")?.takeIf { it.isTextual }?.asText()
                ?: return OrionAgentDelegationResult(false, errorCode = "delegation_prompt_missing")
            if (agentId !in allowedIds || !seen.add(agentId)) {
                return OrionAgentDelegationResult(false, errorCode = "delegation_outside_hierarchy")
            }
            if (title.isBlank() || title.length > 160 ||
                promptText.isBlank() || promptText.length > 12_000
            ) return OrionAgentDelegationResult(false, errorCode = "delegation_child_invalid")
            val role = OrionAgentOrganization.agent(agentId) ?: return OrionAgentDelegationResult(
                false, errorCode = "delegation_agent_unknown"
            )
            val childTask = OrionPersistedAgentTask(
                id = "task-" + UUID.randomUUID().toString().lowercase(),
                teamId = role.teamId,
                agentId = agentId,
                title = title,
                prompt = if (OrionAgentOrganization.directReports(agentId).isNotEmpty()) {
                    OrionAgentDelegationProtocol.wrap(promptText)
                } else promptText,
                createdAtEpochMillis = now,
                parentTaskId = parent.id
            )
            // Do not persist work for a declared role whose provider or policy is
            // not enabled in this runtime. Reject the entire batch atomically.
            if (!runCatching { authorization.isAllowed(childTask) }.getOrDefault(false)) {
                return OrionAgentDelegationResult(false, errorCode = "delegation_child_not_authorized")
            }
            tasks += childTask
        }
        if (!store.enqueueBatch(tasks)) {
            return OrionAgentDelegationResult(false, errorCode = "delegation_batch_persistence_failed")
        }
        return OrionAgentDelegationResult(true, tasks.map { it.id })
    }
}
