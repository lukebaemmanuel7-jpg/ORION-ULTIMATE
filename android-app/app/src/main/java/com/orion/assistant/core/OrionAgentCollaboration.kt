package com.orion.assistant.core

import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Bounded, mission-scoped agent-to-agent messaging.
 *
 * Messages are explicit and pull-based: sending never starts another agent,
 * invokes a tool, or recursively delegates work. The CORE creates one session
 * per plan and only plan participants may exchange messages in that session.
 */
enum class OrionAgentMessageKind {
    KNOWLEDGE, QUESTION, PROGRESS, RESULT, BLOCKER
}

data class OrionAgentMessage(
    val id: String,
    val missionId: String,
    val taskId: String,
    val fromAgentId: String,
    val toAgentId: String,
    val kind: OrionAgentMessageKind,
    val purpose: String,
    val content: String,
    val createdAtNanos: Long
)

data class OrionAgentMessageReceipt(
    val accepted: Boolean,
    val messageId: String? = null,
    val errorCode: String? = null
)

data class OrionAgentCollaborationAuditEntry(
    val messageId: String,
    val fromAgentId: String,
    val toAgentId: String,
    val kind: OrionAgentMessageKind,
    val purpose: String,
    val accepted: Boolean,
    val errorCode: String? = null
)

/** Agent-facing port. It exposes only the current agent's identity. */
class OrionAgentCollaborationContext internal constructor(
    val agentId: String,
    val taskId: String,
    private val session: OrionAgentCollaborationSession,
    private val allowedRecipientsByKind: Map<OrionAgentMessageKind, Set<String>>,
    private val allowedIncomingTaskIds: Set<String>
) {
    fun send(
        toAgentId: String,
        kind: OrionAgentMessageKind,
        purpose: String,
        content: String
    ): OrionAgentMessageReceipt = session.send(
        agentId, taskId, toAgentId, kind, purpose, content,
        allowedRecipientsByKind[kind].orEmpty()
    )

    fun receive(limit: Int = 8): List<OrionAgentMessage> =
        session.receive(agentId, allowedIncomingTaskIds, limit)
}

/** One isolated message space for one CORE orchestration plan. */
class OrionAgentCollaborationSession internal constructor(
    val missionId: String,
    participants: Set<String>,
    private val maxMessages: Int,
    private val maxMessageCharacters: Int,
    private val maxPurposeCharacters: Int,
    private val messageTtlMillis: Long
) {
    private val participants = participants.toMutableSet()
    private val messages = mutableListOf<OrionAgentMessage>()
    private val audit = mutableListOf<OrionAgentCollaborationAuditEntry>()
    private var acceptedMessageCount = 0
    private var closed = false

    private fun purgeExpiredMessages(nowNanos: Long = System.nanoTime()) {
        val ttlNanos = TimeUnit.MILLISECONDS.toNanos(messageTtlMillis)
        messages.removeAll { nowNanos - it.createdAtNanos >= ttlNanos }
    }

    @Synchronized
    internal fun send(
        fromAgentId: String,
        taskId: String,
        toAgentId: String,
        kind: OrionAgentMessageKind,
        purpose: String,
        content: String,
        allowedRecipients: Set<String>
    ): OrionAgentMessageReceipt {
        purgeExpiredMessages()
        val error = when {
            closed -> "mission_closed"
            fromAgentId !in participants || toAgentId !in participants -> "agent_not_in_mission"
            fromAgentId == toAgentId -> "self_message_not_allowed"
            toAgentId !in allowedRecipients -> "recipient_not_authorized_for_task"
            purpose.isBlank() || purpose.length > maxPurposeCharacters -> "invalid_message_purpose"
            content.isBlank() || content.length > maxMessageCharacters -> "invalid_message_content"
            acceptedMessageCount >= maxMessages -> "mission_message_budget_exhausted"
            else -> null
        }
        val id = UUID.randomUUID().toString()
        if (error != null) {
            if (audit.size < maxMessages * 2) {
                audit += OrionAgentCollaborationAuditEntry(
                    id, fromAgentId, toAgentId, kind, purpose.take(maxPurposeCharacters), false, error
                )
            }
            return OrionAgentMessageReceipt(false, errorCode = error)
        }
        val message = OrionAgentMessage(
            id = id,
            missionId = missionId,
            taskId = taskId,
            fromAgentId = fromAgentId,
            toAgentId = toAgentId,
            kind = kind,
            purpose = purpose,
            content = content,
            createdAtNanos = System.nanoTime()
        )
        messages += message
        acceptedMessageCount++
        if (audit.size < maxMessages * 2) {
            audit += OrionAgentCollaborationAuditEntry(
                id, fromAgentId, toAgentId, kind, purpose, true
            )
        }
        return OrionAgentMessageReceipt(true, messageId = id)
    }

    @Synchronized
    internal fun receive(agentId: String, allowedIncomingTaskIds: Set<String>, limit: Int): List<OrionAgentMessage> {
        if (closed || agentId !in participants || limit <= 0) return emptyList()
        purgeExpiredMessages()
        val delivered = messages.asSequence()
            .filter { it.toAgentId == agentId && it.taskId in allowedIncomingTaskIds }
            .take(limit.coerceAtMost(32))
            .toList()
        // Pull semantics: a delivered message is not replayed on the next read.
        messages.removeAll(delivered.toSet())
        return delivered
    }

    /**
     * Admit newly authorized specialists only after CORE has durably recorded
     * the task that requires them. Agent-facing contexts cannot call this method.
     */
    @Synchronized
    internal fun addCoreAuthorizedParticipants(agentIds: Set<String>): Boolean {
        if (closed || agentIds.isEmpty()) return false
        if (agentIds.any { !it.matches(Regex("[a-zA-Z0-9_-]{1,64}")) }) return false
        if ((participants + agentIds).size > 32) return false
        participants.addAll(agentIds)
        return true
    }
    @Synchronized
    internal fun contextFor(
        agentId: String,
        taskId: String,
        allowedRecipientsByKind: Map<OrionAgentMessageKind, Set<String>>,
        allowedIncomingTaskIds: Set<String>
    ): OrionAgentCollaborationContext? {
        if (agentId !in participants || !taskId.matches(Regex("[a-zA-Z0-9_-]{1,64}"))) return null
        val normalized = allowedRecipientsByKind.mapValues { (_, recipients) ->
            recipients.filterTo(linkedSetOf()) { it in participants && it != agentId }
        }
        val normalizedIncoming = allowedIncomingTaskIds.filterTo(linkedSetOf()) {
            it.matches(Regex("[a-zA-Z0-9_-]{1,64}"))
        }
        return OrionAgentCollaborationContext(agentId, taskId, this, normalized, normalizedIncoming)
    }

    @Synchronized
    internal fun discardPendingMessagesFromTask(taskId: String) {
        messages.removeAll { it.taskId == taskId }
    }

    /** Permanently closes this mission's message channel and clears undelivered data. */
    @Synchronized
    internal fun close() {
        if (closed) return
        closed = true
        messages.clear()
    }

    @Synchronized
    fun auditSnapshot(): List<OrionAgentCollaborationAuditEntry> = audit.toList()

    @Synchronized
    fun participantIds(): Set<String> = participants.toSet()

    @Synchronized
    fun messageCount(): Int = acceptedMessageCount
}

/** CORE-owned factory; defaults are intentionally conservative for mobile. */
class OrionAgentCollaborationHub(
    private val maxMessagesPerMission: Int = 64,
    private val maxMessageCharacters: Int = 4_000,
    private val maxPurposeCharacters: Int = 240,
    private val messageTtlMillis: Long = 10 * 60 * 1_000L
) {
    init {
        require(maxMessagesPerMission in 1..512)
        require(maxMessageCharacters in 1..16_384)
        require(maxPurposeCharacters in 16..1_024)
        require(messageTtlMillis in 1_000L..60 * 60 * 1_000L)
    }

    internal fun openMission(participants: Set<String>, missionId: String = UUID.randomUUID().toString()): OrionAgentCollaborationSession {
        require(missionId.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        require(participants.isNotEmpty() && participants.size <= 32)
        require(participants.all { it.matches(Regex("[a-zA-Z0-9_-]{1,64}")) })
        return OrionAgentCollaborationSession(
            missionId = missionId,
            participants = participants,
            maxMessages = maxMessagesPerMission,
            maxMessageCharacters = maxMessageCharacters,
            maxPurposeCharacters = maxPurposeCharacters,
            messageTtlMillis = messageTtlMillis
        )
    }
}
