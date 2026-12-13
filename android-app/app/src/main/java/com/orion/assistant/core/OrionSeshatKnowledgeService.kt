package com.orion.assistant.core

data class OrionKnowledgeRequest(
    val requesterAgentId: String,
    val query: String,
    val domain: String = "general",
    val need: String = "reliable explanation and references",
    val priority: OrionKnowledgePriority = OrionKnowledgePriority.NORMAL,
    val recipients: Set<String> = setOf(requesterAgentId),
    val maxResults: Int = 5
) {
    init {
        require(requesterAgentId.matches(Regex("[a-z][a-z0-9_.-]{1,47}")))
        require(query.isNotBlank() && query.length <= 4_000)
        require(domain.isNotBlank() && domain.length <= 120)
        require(need.isNotBlank() && need.length <= 500)
        require(recipients.isNotEmpty() && recipients.size <= 12)
        require(recipients.all { it.matches(Regex("[a-z][a-z0-9_.-]{1,47}")) })
        require(maxResults in 1..10)
    }

    companion object {
        fun encode(request: OrionKnowledgeRequest): String {
            fun field(value: String, limit: Int): String =
                value.replace("|", " ").replace("\n", " ").replace("\r", " ").take(limit)
            return listOf(
                "SESHAT_REQUEST",
                "requester=" + request.requesterAgentId,
                "domain=" + field(request.domain, 120),
                "need=" + field(request.need, 500),
                "priority=" + request.priority.name,
                "recipients=" + request.recipients.sorted().joinToString(","),
                "limit=" + request.maxResults,
                "query=" + field(request.query, 4_000)
            ).joinToString("\n")
        }

        fun decode(value: String, fallbackRequester: String = "orion"): OrionKnowledgeRequest {
            if (!value.startsWith("SESHAT_REQUEST\n")) {
                return OrionKnowledgeRequest(fallbackRequester, value.trim().take(4_000))
            }
            val fields = value.lineSequence().drop(1).mapNotNull { line ->
                val split = line.indexOf('=')
                if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
            }.toMap()
            val requester = fields["requester"] ?: fallbackRequester
            val recipients = fields["recipients"].orEmpty().split(',')
                .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                .ifEmpty { setOf(requester) }
            val priority = runCatching {
                OrionKnowledgePriority.valueOf(fields["priority"].orEmpty())
            }.getOrDefault(OrionKnowledgePriority.NORMAL)
            return OrionKnowledgeRequest(
                requesterAgentId = requester,
                query = fields["query"].orEmpty().trim().take(4_000),
                domain = fields["domain"] ?: "general",
                need = fields["need"] ?: "reliable explanation and references",
                priority = priority,
                recipients = recipients,
                maxResults = fields["limit"]?.toIntOrNull()?.coerceIn(1, 10) ?: 5
            )
        }
    }
}

enum class OrionKnowledgePriority { LOW, NORMAL, HIGH, CRITICAL }
enum class OrionKnowledgeAcquisitionStatus { DELIVERED, PARTIAL, NOT_FOUND }

data class OrionKnowledgeAcquisitionResult(
    val status: OrionKnowledgeAcquisitionStatus,
    val items: List<OrionKnowledgeItem>,
    val deliveredTo: Map<String, Int>,
    val searchedLocal: Boolean,
    val searchedOnline: Boolean,
    val notes: List<String> = emptyList()
)

fun interface OrionKnowledgeDeliveryPort {
    fun deliver(agentId: String, item: OrionKnowledgeItem): Boolean
}

object NoOpOrionKnowledgeDeliveryPort : OrionKnowledgeDeliveryPort {
    override fun deliver(agentId: String, item: OrionKnowledgeItem): Boolean = false
}

/** Persists a separate encrypted inbox entry for each intended agent. */
class OrionRepositoryKnowledgeInbox(private val repository: OrionKnowledgeRepository) : OrionKnowledgeDeliveryPort {
    override fun deliver(agentId: String, item: OrionKnowledgeItem): Boolean {
        val inboxItem = item.copy(
            title = "[Inbox:$agentId] ${item.title}",
            source = "orion://inbox/$agentId/" + (item.source ?: item.title).hashCode().toUInt().toString(16)
        )
        val alreadyDelivered = runCatching {
            repository.search(inboxItem.title, 50).any { it.source == inboxItem.source }
        }.getOrDefault(false)
        return alreadyDelivered || repository.save(inboxItem)
    }

    fun read(agentId: String, query: String, limit: Int = 10): List<OrionKnowledgeItem> =
        repository.search(query, limit.coerceIn(1, 50))
            .filter { it.source?.startsWith("orion://inbox/$agentId/") == true }
            .map { it.copy(title = it.title.removePrefix("[Inbox:$agentId] ")) }
}

/** SESHAT retrieves locally first, then online, validates provenance and distributes targeted results. */
class OrionSeshatKnowledgeService(
    private val repository: OrionKnowledgeRepository,
    private val searchProvider: OrionSearchProvider,
    private val deliveryPort: OrionKnowledgeDeliveryPort = NoOpOrionKnowledgeDeliveryPort
) {
    fun acquire(request: OrionKnowledgeRequest): OrionKnowledgeAcquisitionResult {
        val notes = mutableListOf<String>()
        val local = runCatching { repository.search(request.query, request.maxResults) }
            .onFailure { notes += "local_repository_unavailable" }
            .getOrDefault(emptyList())
            .filter { isUsable(it) && it.source?.startsWith("orion://inbox/") != true }
            .distinctBy(::identity).take(request.maxResults)

        val needsOnline = local.size < request.maxResults
        val online = if (needsOnline) {
            runCatching { searchProvider.search(request.query, request.maxResults - local.size) }
                .onFailure { notes += "online_search_unavailable" }
                .getOrDefault(emptyList())
                .filter { isUsable(it) && isHttpSource(it.source) }
                .distinctBy(::identity)
        } else emptyList()

        val seen = mutableSetOf<String>()
        val acquired = (local + online).filter { seen.add(identity(it)) }.take(request.maxResults)
        val onlineKeys = online.mapTo(mutableSetOf(), ::identity)
        acquired.filter { identity(it) in onlineKeys }.forEach { item ->
            val persisted = runCatching { repository.save(item) }.getOrDefault(false)
            if (!persisted) notes += "knowledge_persistence_failed"
        }

        val deliveryCounts = linkedMapOf<String, Int>()
        request.recipients.sorted().forEach { recipient ->
            var delivered = 0
            acquired.forEach { item ->
                if (runCatching { deliveryPort.deliver(recipient, item) }.getOrDefault(false)) delivered++
            }
            if (delivered > 0) deliveryCounts[recipient] = delivered
        }

        val deliveredCount = deliveryCounts.values.sum()
        val expectedCount = acquired.size * request.recipients.size
        val status = when {
            acquired.isEmpty() -> OrionKnowledgeAcquisitionStatus.NOT_FOUND
            deliveredCount == expectedCount -> OrionKnowledgeAcquisitionStatus.DELIVERED
            else -> OrionKnowledgeAcquisitionStatus.PARTIAL
        }
        return OrionKnowledgeAcquisitionResult(
            status, acquired, deliveryCounts, true, needsOnline, notes.distinct()
        )
    }

    private fun isUsable(item: OrionKnowledgeItem): Boolean =
        item.title.isNotBlank() && item.content.isNotBlank() &&
            item.title.length <= 500 && item.content.length <= 16_000 &&
            (item.source == null || item.source.length <= 2_000)

    private fun isHttpSource(source: String?): Boolean =
        source?.startsWith("https://", true) == true

    private fun identity(item: OrionKnowledgeItem): String {
        val source = item.source?.trim()?.lowercase().orEmpty()
        return if (source.isNotEmpty()) "source:$source"
        else "content:" + item.title.trim().lowercase() + "|" + item.content.trim().lowercase().take(1_000)
    }
}

/**
 * Immediate, evidence-backed knowledge request port for specialists blocked
 * by a real mission gap. Calling it always triggers local-first SESHAT acquisition.
 */
class OrionUrgentKnowledgeRequestRouter(
    private val service: OrionSeshatKnowledgeService,
    private val evidenceRecorder: OrionKnowledgeGapRecorder? = null
) {
    fun request(
        requesterAgentId: String,
        missionId: String,
        query: String,
        domain: String,
        reason: String,
        recipients: Set<String> = setOf(requesterAgentId),
        critical: Boolean = false,
        maxResults: Int = 5
    ): OrionKnowledgeAcquisitionResult {
        require(missionId.isNotBlank() && missionId.length <= 128) { "Identifiant de mission invalide." }
        require(reason.isNotBlank() && reason.length <= 500) { "Une justification réelle est obligatoire." }
        val result = service.acquire(
            OrionKnowledgeRequest(
                requesterAgentId = requesterAgentId,
                query = query,
                domain = domain,
                need = "Demande urgente pour la mission $missionId : $reason",
                priority = if (critical) OrionKnowledgePriority.CRITICAL else OrionKnowledgePriority.HIGH,
                recipients = recipients,
                maxResults = maxResults
            )
        )
        if (result.items.isEmpty() && result.notes.isEmpty()) {
            evidenceRecorder?.record(
                requesterAgentId,
                missionId,
                OrionKnowledgeGapSignal(query, domain, reason, blocking = true)
            )
        }
        return result
    }
}
