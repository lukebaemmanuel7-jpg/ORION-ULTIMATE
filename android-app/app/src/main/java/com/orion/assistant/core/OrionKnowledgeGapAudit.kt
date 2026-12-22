package com.orion.assistant.core

import java.security.MessageDigest
import java.text.Normalizer

data class OrionKnowledgeGapSignal(
    val query: String,
    val domain: String,
    val reason: String,
    val blocking: Boolean = false
) {
    init {
        require(query.isNotBlank() && query.length <= 4_000)
        require(domain.isNotBlank() && domain.length <= 120)
        require(reason.isNotBlank() && reason.length <= 500)
    }
}

data class OrionKnowledgeGapEvidence(
    val agentId: String,
    val missionId: String,
    val signal: OrionKnowledgeGapSignal,
    val observedAtMillis: Long
) {
    init {
        require(agentId.matches(Regex("[a-z][a-z0-9_.-]{1,47}")))
        require(missionId.isNotBlank() && missionId.length <= 128)
        require(observedAtMillis >= 0L)
    }
}

enum class OrionKnowledgeGapRequestStatus { PENDING, FULFILLED }

data class OrionKnowledgeGapRequestRecord(
    val requestId: String,
    val agentId: String,
    val query: String,
    val domain: String,
    val need: String,
    val priority: OrionKnowledgePriority,
    val missionIds: Set<String>,
    val createdAtMillis: Long,
    val status: OrionKnowledgeGapRequestStatus = OrionKnowledgeGapRequestStatus.PENDING
) {
    init {
        require(requestId.matches(Regex("[a-f0-9]{64}")))
        require(agentId.matches(Regex("[a-z][a-z0-9_.-]{1,47}")))
        require(query.isNotBlank() && query.length <= 4_000)
        require(domain.isNotBlank() && domain.length <= 120)
        require(need.isNotBlank() && need.length <= 500)
        require(missionIds.isNotEmpty() && missionIds.size <= 32)
        require(missionIds.all { it.isNotBlank() && it.length <= 128 })
        require(createdAtMillis >= 0L)
    }
}

/** Host persistence port; evidence is recorded only when a specialist reports a real gap. */
interface OrionKnowledgeGapStore : OrionKnowledgeGapRecorder {
    fun evidenceSince(cutoffMillis: Long): List<OrionKnowledgeGapEvidence>
    fun listRequests(): List<OrionKnowledgeGapRequestRecord>
    fun saveRequest(request: OrionKnowledgeGapRequestRecord)
    fun markFulfilled(requestId: String): Boolean
    fun pendingRequests(limit: Int = 20): List<OrionKnowledgeGapRequestRecord>

    /** Atomically reserves an urgent-request slot across process restarts when supported. */
    fun reserveUrgentBudget(
        missionId: String,
        agentId: String,
        nowMillis: Long,
        maxRequests: Int,
        windowMillis: Long
    ): Boolean? = null
}

fun interface OrionKnowledgeGapRecorder {
    fun record(
        agentId: String,
        missionId: String,
        signal: OrionKnowledgeGapSignal,
        observedAtMillis: Long
    )

}

fun OrionKnowledgeGapRecorder.record(
    agentId: String,
    missionId: String,
    signal: OrionKnowledgeGapSignal
) = record(agentId, missionId, signal, System.currentTimeMillis())

private fun normalizeKnowledgeGapQuery(value: String): String =
    Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

class InMemoryOrionKnowledgeGapStore(
    private val maxEvidence: Int = 500,
    private val maxRequests: Int = 100
) : OrionKnowledgeGapStore {
    private val evidence = mutableListOf<OrionKnowledgeGapEvidence>()
    private val requests = linkedMapOf<String, OrionKnowledgeGapRequestRecord>()
    private val urgentBudgets = linkedMapOf<String, Pair<Int, Long>>()

    init {
        require(maxEvidence in 1..5_000)
        require(maxRequests in 1..1_000)
    }

    override fun record(agentId: String, missionId: String, signal: OrionKnowledgeGapSignal, observedAtMillis: Long) {
        val entry = OrionKnowledgeGapEvidence(agentId, missionId, signal, observedAtMillis)
        synchronized(this) {
            val key = evidenceKey(entry)
            val duplicateIndex = evidence.indexOfFirst { evidenceKey(it) == key }
            if (duplicateIndex < 0) {
                evidence += entry
                while (evidence.size > maxEvidence) evidence.removeAt(0)
            } else {
                val existing = evidence[duplicateIndex]
                evidence[duplicateIndex] = existing.copy(
                    signal = existing.signal.copy(
                        reason = listOf(existing.signal.reason, signal.reason)
                            .distinct().joinToString("; ").take(500),
                        blocking = existing.signal.blocking || signal.blocking
                    ),
                    observedAtMillis = maxOf(existing.observedAtMillis, observedAtMillis)
                )
            }
        }
    }

    override fun evidenceSince(cutoffMillis: Long): List<OrionKnowledgeGapEvidence> =
        synchronized(this) { evidence.filter { it.observedAtMillis >= cutoffMillis }.toList() }

    override fun listRequests(): List<OrionKnowledgeGapRequestRecord> =
        synchronized(this) { requests.values.toList() }

    override fun saveRequest(request: OrionKnowledgeGapRequestRecord) {
        synchronized(this) {
            val existing = requests.values.firstOrNull {
                it.status == OrionKnowledgeGapRequestStatus.PENDING &&
                    it.agentId == request.agentId &&
                    normalizeKnowledgeGapQuery(it.query) == normalizeKnowledgeGapQuery(request.query)
            }
            if (existing != null) {
                val mergedMissions = (existing.missionIds + request.missionIds).take(32).toSet()
                requests[existing.requestId] = existing.copy(
                    need = (listOf(existing.need, request.need).distinct().joinToString("; ")).take(500),
                    priority = if (existing.priority.ordinal >= request.priority.ordinal) existing.priority else request.priority,
                    missionIds = mergedMissions
                )
                return
            }
            if (request.requestId !in requests) {
                require(requests.size < maxRequests) { "La file de demandes de connaissances est pleine." }
                requests[request.requestId] = request
            }
        }
    }

    override fun reserveUrgentBudget(
        missionId: String,
        agentId: String,
        nowMillis: Long,
        maxRequests: Int,
        windowMillis: Long
    ): Boolean = synchronized(this) {
        require(missionId.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        require(agentId.matches(Regex("[a-z][a-z0-9_.-]{1,47}")))
        require(nowMillis >= 0L)
        require(maxRequests in 1..5 && windowMillis in 1_000L..86_400_000L)
        urgentBudgets.entries.removeAll { nowMillis - it.value.second > windowMillis }
        val budgetKey = "$missionId|$agentId"
        val current = urgentBudgets.remove(budgetKey)
        if ((current?.first ?: 0) >= maxRequests) {
            if (current != null) urgentBudgets[budgetKey] = current
            return@synchronized false
        }
        urgentBudgets[budgetKey] = ((current?.first ?: 0) + 1) to nowMillis
        while (urgentBudgets.size > 1_000) {
            urgentBudgets.remove(urgentBudgets.keys.first())
        }
        true
    }

    override fun markFulfilled(requestId: String): Boolean = synchronized(this) {
        val current = requests[requestId] ?: return@synchronized false
        requests[requestId] = current.copy(status = OrionKnowledgeGapRequestStatus.FULFILLED)
        true
    }

    override fun pendingRequests(limit: Int): List<OrionKnowledgeGapRequestRecord> =
        synchronized(this) {
            if (limit <= 0) emptyList()
            else requests.values
                .filter { it.status == OrionKnowledgeGapRequestStatus.PENDING }
                .sortedWith(compareByDescending<OrionKnowledgeGapRequestRecord> { it.priority.ordinal }.thenBy { it.createdAtMillis })
                .take(limit)
        }

    private fun evidenceKey(item: OrionKnowledgeGapEvidence): String =
        item.agentId + "|" + item.missionId + "|" + normalizeKnowledgeGapQuery(item.signal.query)
}

/**
 * Weekly audit is evidence-driven: one isolated gap never creates a request.
 * Two distinct missions must show the same gap before a normal request is queued.
 */
class OrionWeeklyKnowledgeAuditor(
    private val store: OrionKnowledgeGapStore,
    private val lookbackMillis: Long = 7L * 24 * 60 * 60 * 1_000L,
    private val minDistinctMissions: Int = 2,
    private val maxRequestsPerAgent: Int = 2,
    private val maxRequestsPerAudit: Int = 20,
    private val knowledgeAlreadyInInbox: (agentId: String, query: String) -> Boolean = { _, _ -> false }
) {
    init {
        require(lookbackMillis in 24L * 60 * 60 * 1_000L..30L * 24 * 60 * 60 * 1_000L)
        require(minDistinctMissions in 2..10)
        require(maxRequestsPerAgent in 1..10)
        require(maxRequestsPerAudit in 1..100)
    }

    fun audit(
        agentIds: Set<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<OrionKnowledgeGapRequestRecord> {
        if (agentIds.isEmpty()) return emptyList()
        require(agentIds.all { it.matches(Regex("[a-z][a-z0-9_.-]{1,47}")) })
        val cutoff = (nowMillis - lookbackMillis).coerceAtLeast(0L)
        val evidence = store.evidenceSince(cutoff)
            .filter { it.agentId in agentIds && it.signal.query.isNotBlank() }
        if (evidence.isEmpty()) return emptyList()

        val existing = store.listRequests()
            .filter {
                it.status == OrionKnowledgeGapRequestStatus.PENDING ||
                    it.createdAtMillis >= cutoff
            }
            .mapTo(mutableSetOf()) { it.agentId + "|" + normalizeKnowledgeGapQuery(it.query) }

        val perAgent = mutableMapOf<String, Int>()
        val created = mutableListOf<OrionKnowledgeGapRequestRecord>()
        val groups = evidence.groupBy {
            it.agentId + "|" + normalizeKnowledgeGapQuery(it.signal.query)
        }.toSortedMap()

        for ((key, group) in groups) {
            if (created.size >= maxRequestsPerAudit) break
            val agentId = group.first().agentId
            if (perAgent.getOrDefault(agentId, 0) >= maxRequestsPerAgent) continue
            val missions = group.map { it.missionId }.distinct().toSortedSet()
            if (missions.size < minDistinctMissions || key in existing) continue

            val first = group.maxBy { it.observedAtMillis }
            if (runCatching { knowledgeAlreadyInInbox(agentId, first.signal.query) }.getOrDefault(false)) {
                continue
            }
            val priority = if (group.any { it.signal.blocking }) {
                OrionKnowledgePriority.HIGH
            } else {
                OrionKnowledgePriority.NORMAL
            }
            val request = OrionKnowledgeGapRequestRecord(
                requestId = requestId(agentId, key, nowMillis / lookbackMillis),
                agentId = agentId,
                query = first.signal.query.trim().take(4_000),
                domain = first.signal.domain.trim().take(120),
                need = group.map { it.signal.reason }.distinct().take(3).joinToString("; ").take(500),
                priority = priority,
                missionIds = missions.take(32).toSet(),
                createdAtMillis = nowMillis
            )
            store.saveRequest(request)
            created += request
            existing += key
            perAgent[agentId] = perAgent.getOrDefault(agentId, 0) + 1
        }
        return created.toList()
    }

    private fun requestId(agentId: String, key: String, bucket: Long): String =
        MessageDigest.getInstance("SHA-256")
            .digest("$agentId|$key|$bucket".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

}
