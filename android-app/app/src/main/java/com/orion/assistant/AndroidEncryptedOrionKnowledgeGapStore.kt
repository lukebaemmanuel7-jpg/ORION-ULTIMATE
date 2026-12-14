package com.orion.assistant

import com.orion.assistant.core.OrionKnowledgeGapEvidence
import com.orion.assistant.core.OrionKnowledgeGapRequestRecord
import com.orion.assistant.core.OrionKnowledgeGapRequestStatus
import com.orion.assistant.core.OrionKnowledgeGapSignal
import com.orion.assistant.core.OrionKnowledgeGapStore
import com.orion.assistant.core.OrionKnowledgePriority
import org.json.JSONArray
import org.json.JSONObject

private object AndroidOrionKnowledgeGapStoreLock { val lock = Any() }

/** Encrypted bounded evidence and request queue shared by CORE and the weekly worker. */
class AndroidEncryptedOrionKnowledgeGapStore(
    private val preferences: AndroidEncryptedOrionPreferences,
    private val maxEvidence: Int = 500,
    private val maxRequests: Int = 100
) : OrionKnowledgeGapStore {
    init {
        require(maxEvidence in 1..5_000)
        require(maxRequests in 1..1_000)
    }

    override fun record(
        agentId: String,
        missionId: String,
        signal: OrionKnowledgeGapSignal,
        observedAtMillis: Long
    ) = synchronized(AndroidOrionKnowledgeGapStoreLock.lock) {
        OrionKnowledgeGapEvidence(agentId, missionId, signal, observedAtMillis)
        val state = readState()
        val evidence = state.optJSONArray(EVIDENCE_KEY) ?: JSONArray()
        val key = "$agentId|$missionId|${normalize(signal.query)}"
        val duplicateIndex = (0 until evidence.length()).firstOrNull { index ->
            val item = evidence.getJSONObject(index)
            "${item.getString("agentId")}|${item.getString("missionId")}|${normalize(item.getString("query"))}" == key
        }
        if (duplicateIndex == null) {
            evidence.put(
                JSONObject()
                    .put("agentId", agentId)
                    .put("missionId", missionId)
                    .put("query", signal.query)
                    .put("domain", signal.domain)
                    .put("reason", signal.reason)
                    .put("blocking", signal.blocking)
                    .put("observedAt", observedAtMillis)
            )
            while (evidence.length() > maxEvidence) evidence.remove(0)
        } else {
            val existing = evidence.getJSONObject(duplicateIndex)
            existing.put("blocking", existing.optBoolean("blocking", false) || signal.blocking)
            existing.put(
                "reason",
                listOf(existing.optString("reason"), signal.reason).filter { it.isNotBlank() }
                    .distinct().joinToString("; ").take(500)
            )
            existing.put("observedAt", maxOf(existing.optLong("observedAt", 0L), observedAtMillis))
            evidence.put(duplicateIndex, existing)
        }
        state.put(EVIDENCE_KEY, evidence)
        writeState(state)
    }

    override fun evidenceSince(cutoffMillis: Long): List<OrionKnowledgeGapEvidence> =
        synchronized(AndroidOrionKnowledgeGapStoreLock.lock) {
            val array = readState().optJSONArray(EVIDENCE_KEY) ?: JSONArray()
            (0 until array.length()).mapNotNull { index ->
                val item = array.getJSONObject(index)
                val observedAt = item.optLong("observedAt", 0L)
                if (observedAt < cutoffMillis) return@mapNotNull null
                OrionKnowledgeGapEvidence(
                    agentId = item.getString("agentId"),
                    missionId = item.getString("missionId"),
                    signal = OrionKnowledgeGapSignal(
                        query = item.getString("query"),
                        domain = item.getString("domain"),
                        reason = item.getString("reason"),
                        blocking = item.optBoolean("blocking", false)
                    ),
                    observedAtMillis = observedAt
                )
            }
        }

    override fun listRequests(): List<OrionKnowledgeGapRequestRecord> =
        synchronized(AndroidOrionKnowledgeGapStoreLock.lock) {
            val array = readState().optJSONArray(REQUESTS_KEY) ?: JSONArray()
            (0 until array.length()).map { index -> decodeRequest(array.getJSONObject(index)) }
        }

    override fun saveRequest(request: OrionKnowledgeGapRequestRecord) =
        synchronized(AndroidOrionKnowledgeGapStoreLock.lock) {
            val state = readState()
            val requests = state.optJSONArray(REQUESTS_KEY) ?: JSONArray()
            val existingIndex = (0 until requests.length()).firstOrNull { index ->
                val existing = decodeRequest(requests.getJSONObject(index))
                existing.status == OrionKnowledgeGapRequestStatus.PENDING &&
                    existing.agentId == request.agentId &&
                    normalize(existing.query) == normalize(request.query)
            }
            if (existingIndex != null) {
                val existing = decodeRequest(requests.getJSONObject(existingIndex))
                val merged = existing.copy(
                    need = listOf(existing.need, request.need).distinct().joinToString("; ").take(500),
                    priority = if (existing.priority.ordinal >= request.priority.ordinal) existing.priority else request.priority,
                    missionIds = (existing.missionIds + request.missionIds).take(32).toSet()
                )
                requests.put(existingIndex, encodeRequest(merged))
                state.put(REQUESTS_KEY, requests)
                writeState(state)
                return@synchronized
            }
            if ((0 until requests.length()).any {
                    requests.getJSONObject(it).optString("requestId") == request.requestId
                }
            ) return@synchronized
            while (requests.length() >= maxRequests) {
                val fulfilledIndex = (0 until requests.length()).firstOrNull { index ->
                    requests.getJSONObject(index).optString("status") ==
                        OrionKnowledgeGapRequestStatus.FULFILLED.name
                } ?: break
                requests.remove(fulfilledIndex)
            }
            require(requests.length() < maxRequests) { "La file de demandes SESHAT est pleine." }
            requests.put(encodeRequest(request))
            state.put(REQUESTS_KEY, requests)
            writeState(state)
        }

    override fun markFulfilled(requestId: String): Boolean =
        synchronized(AndroidOrionKnowledgeGapStoreLock.lock) {
            val state = readState()
            val requests = state.optJSONArray(REQUESTS_KEY) ?: JSONArray()
            var changed = false
            for (index in 0 until requests.length()) {
                val item = requests.getJSONObject(index)
                if (item.optString("requestId") == requestId) {
                    item.put("status", OrionKnowledgeGapRequestStatus.FULFILLED.name)
                    changed = true
                    break
                }
            }
            if (changed) {
                state.put(REQUESTS_KEY, requests)
                writeState(state)
            }
            changed
        }

    override fun pendingRequests(limit: Int): List<OrionKnowledgeGapRequestRecord> =
        if (limit <= 0) emptyList()
        else listRequests()
            .filter { it.status == OrionKnowledgeGapRequestStatus.PENDING }
            .sortedWith(compareByDescending<OrionKnowledgeGapRequestRecord> { it.priority.ordinal }.thenBy { it.createdAtMillis })
            .take(limit)

    override fun reserveUrgentBudget(
        missionId: String,
        agentId: String,
        nowMillis: Long,
        maxRequests: Int,
        windowMillis: Long
    ): Boolean = synchronized(AndroidOrionKnowledgeGapStoreLock.lock) {
        runCatching {
            require(missionId.matches(Regex("[A-Za-z0-9_-]{1,64}")))
            require(agentId.matches(Regex("[a-z][a-z0-9_.-]{1,47}")))
            require(nowMillis >= 0L)
            require(maxRequests in 1..5 && windowMillis in 1_000L..86_400_000L)
            val state = readState()
            val stored = state.optJSONArray(URGENT_BUDGETS_KEY) ?: JSONArray()
            val active = JSONArray()
            for (index in 0 until stored.length()) {
                val item = stored.getJSONObject(index)
                val updatedAt = item.optLong("updatedAt", 0L)
                val age = nowMillis - updatedAt
                if (age < 0L || age <= windowMillis) active.put(item)
            }
            val existingIndex = (0 until active.length()).firstOrNull {
                val entry = active.getJSONObject(it)
                entry.optString("missionId") == missionId &&
                    entry.optString("agentId") == agentId
            }
            val currentCount = existingIndex?.let {
                active.getJSONObject(it).optInt("count", 0)
            } ?: 0
            if (currentCount >= maxRequests) return@synchronized false
            val entry = JSONObject()
                .put("missionId", missionId)
                .put("agentId", agentId)
                .put("count", currentCount + 1)
                .put("updatedAt", nowMillis)
            if (existingIndex != null) active.remove(existingIndex)
            active.put(entry)
            while (active.length() > MAX_URGENT_BUDGETS) active.remove(0)
            state.put(URGENT_BUDGETS_KEY, active)
            writeState(state)
            true
        }.getOrDefault(false)
    }

    private fun readState(): JSONObject =
        JSONObject(preferences.getString(STATE_KEY, "{}") ?: "{}")

    private fun writeState(state: JSONObject) {
        preferences.putString(STATE_KEY, state.toString())
    }

    private fun encodeRequest(request: OrionKnowledgeGapRequestRecord): JSONObject =
        JSONObject()
            .put("requestId", request.requestId)
            .put("agentId", request.agentId)
            .put("query", request.query)
            .put("domain", request.domain)
            .put("need", request.need)
            .put("priority", request.priority.name)
            .put("missionIds", JSONArray(request.missionIds.toList()))
            .put("createdAt", request.createdAtMillis)
            .put("status", request.status.name)

    private fun decodeRequest(item: JSONObject): OrionKnowledgeGapRequestRecord {
        val missions = item.optJSONArray("missionIds") ?: JSONArray()
        return OrionKnowledgeGapRequestRecord(
            requestId = item.getString("requestId"),
            agentId = item.getString("agentId"),
            query = item.getString("query"),
            domain = item.getString("domain"),
            need = item.getString("need"),
            priority = runCatching {
                OrionKnowledgePriority.valueOf(item.getString("priority"))
            }.getOrDefault(OrionKnowledgePriority.NORMAL),
            missionIds = (0 until missions.length()).map { missions.getString(it) }.toSet(),
            createdAtMillis = item.getLong("createdAt"),
            status = runCatching {
                OrionKnowledgeGapRequestStatus.valueOf(item.getString("status"))
            }.getOrDefault(OrionKnowledgeGapRequestStatus.PENDING)
        )
    }

    private fun normalize(value: String): String =
        java.text.Normalizer.normalize(value.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private companion object {
        const val STATE_KEY = "seshat.knowledge.gaps.v1"
        const val EVIDENCE_KEY = "evidence"
        const val REQUESTS_KEY = "requests"
        const val URGENT_BUDGETS_KEY = "urgentBudgets"
        const val MAX_URGENT_BUDGETS = 1_000
    }
}
