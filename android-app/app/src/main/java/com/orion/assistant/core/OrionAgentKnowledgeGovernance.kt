package com.orion.assistant.core

import java.time.Duration
import java.time.Instant

/** Evidence must be observed in real work; an agent name alone never creates a ticket. */
data class OrionKnowledgeGapEvidence(
    val agentId: String,
    val topic: String,
    val reason: String,
    val observedAt: Instant,
    val confidence: Double,
    val blockingTaskId: String? = null
) {
    init {
        require(agentId.matches(Regex("[a-z][a-z0-9_.-]{1,47}")))
        require(topic.isNotBlank() && topic.length <= 500)
        require(reason.isNotBlank() && reason.length <= 1_000)
        require(confidence in 0.0..1.0)
    }
}

data class OrionWeeklyKnowledgeAudit(
    val evaluatedAgentIds: Set<String>,
    val gaps: List<OrionKnowledgeGapEvidence>,
    val createdRequests: List<OrionKnowledgeRequest>,
    val agentsWithoutNeeds: Set<String>,
    val skippedAsNotDue: Boolean
)

/** Pure, deterministic weekly policy. Caller supplies observations from mission traces/benchmarks. */
class OrionWeeklyKnowledgeAuditor(
    private val interval: Duration = Duration.ofDays(7),
    private val minimumConfidence: Double = 0.75
) {
    init {
        require(!interval.isNegative && !interval.isZero)
        require(minimumConfidence in 0.0..1.0)
    }

    fun audit(
        registeredAgentIds: Set<String>,
        evidence: List<OrionKnowledgeGapEvidence>,
        lastAuditAt: Instant?,
        now: Instant
    ): OrionWeeklyKnowledgeAudit {
        val agents = registeredAgentIds.filter { it.matches(Regex("[a-z][a-z0-9_.-]{1,47}")) }.toSet()
        val due = lastAuditAt == null || Duration.between(lastAuditAt, now) >= interval
        if (!due) return OrionWeeklyKnowledgeAudit(agents, emptyList(), emptyList(), agents, true)

        val realGaps = evidence.filter {
            it.agentId in agents && it.confidence >= minimumConfidence &&
                !it.topic.isBlank() && !it.reason.isBlank() &&
                !it.observedAt.isAfter(now)
        }.distinctBy { "${it.agentId}|${it.topic.trim().lowercase()}" }

        val requests = realGaps.map { gap ->
            OrionKnowledgeRequest(
                requesterAgentId = gap.agentId,
                query = gap.topic,
                domain = "agent-knowledge-audit",
                need = gap.reason,
                priority = OrionKnowledgePriority.NORMAL,
                recipients = setOf(gap.agentId)
            )
        }
        return OrionWeeklyKnowledgeAudit(
            evaluatedAgentIds = agents,
            gaps = realGaps,
            createdRequests = requests,
            agentsWithoutNeeds = agents - realGaps.map { it.agentId }.toSet(),
            skippedAsNotDue = false
        )
    }
}

/** Urgent knowledge requests bypass the weekly audit and enter SESHAT immediately. */
class OrionUrgentKnowledgeRequestRouter(private val seshat: OrionSeshatKnowledgeService) {
    fun requestImmediately(request: OrionKnowledgeRequest): OrionKnowledgeAcquisitionResult =
        seshat.acquire(request.copy(priority = OrionKnowledgePriority.CRITICAL))
}
