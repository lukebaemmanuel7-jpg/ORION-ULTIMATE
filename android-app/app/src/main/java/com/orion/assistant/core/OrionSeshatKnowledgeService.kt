package com.orion.assistant.core

import java.security.MessageDigest
import java.net.URI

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
        require(isKnownAgentId(requesterAgentId)) { "Agent demandeur non enregistré." }
        require(query.isNotBlank() && query.length <= 4_000)
        require(domain.isNotBlank() && domain.length <= 120)
        require(need.isNotBlank() && need.length <= 500)
        require(recipients.isNotEmpty() && recipients.size <= 12)
        require(recipients.all {
            it.matches(Regex("[a-z][a-z0-9_.-]{1,47}")) && isKnownAgentId(it)
        }) { "Un destinataire SESHAT n'est pas enregistré." }
        require(maxResults in 1..10)
    }

    companion object {
        private val BUILT_IN_AGENT_IDS = setOf("orion", "conversation", "memory", "watchtower")

        internal fun isKnownAgentId(id: String): Boolean =
            id.matches(Regex("[a-z][a-z0-9_.-]{1,47}")) &&
                (id in BUILT_IN_AGENT_IDS || OrionAgentPersonaCatalog.find(id) != null)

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
            require(value.length <= 5_000) { "Requête SESHAT trop longue." }
            if (!value.startsWith("SESHAT_REQUEST\n")) {
                return OrionKnowledgeRequest(fallbackRequester, value.trim().take(4_000))
            }
            val fields = decodeFields(value)
            val requester = fields["requester"] ?: fallbackRequester
            val recipients = fields["recipients"].orEmpty().split(',')
                .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                .ifEmpty { setOf(requester) }
            return OrionKnowledgeRequest(
                requesterAgentId = requester,
                query = fields["query"].orEmpty().trim().take(4_000),
                domain = fields["domain"] ?: "general",
                need = fields["need"] ?: "reliable explanation and references",
                priority = parsePriority(fields["priority"]),
                recipients = recipients,
                maxResults = fields["limit"]?.toIntOrNull()?.coerceIn(1, 10) ?: 5
            )
        }

        /**
         * Reads retrieval parameters from a CORE-dispatched task only.
         * Encoded requester and recipient fields are untrusted and ignored.
         */
        fun decodeForCore(value: String): OrionKnowledgeRequest {
            require(value.length <= 5_000) { "Requête SESHAT trop longue." }
            if (!value.startsWith("SESHAT_REQUEST\n")) {
                return OrionKnowledgeRequest("orion", value.trim().take(4_000), recipients = setOf("orion"))
            }
            val fields = decodeFields(value)
            return OrionKnowledgeRequest(
                requesterAgentId = "orion",
                query = fields["query"].orEmpty().trim().take(4_000),
                domain = fields["domain"] ?: "general",
                need = fields["need"] ?: "reliable explanation and references",
                priority = parsePriority(fields["priority"]),
                recipients = setOf("orion"),
                maxResults = fields["limit"]?.toIntOrNull()?.coerceIn(1, 10) ?: 5
            )
        }

        private fun decodeFields(value: String): Map<String, String> {
            val entries = value.lineSequence().drop(1).mapNotNull { line ->
                val split = line.indexOf('=')
                if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
            }.toList()
            require(entries.map { it.first }.distinct().size == entries.size) {
                "Champs SESHAT dupliqués."
            }
            return entries.toMap()
        }

        private fun parsePriority(value: String?): OrionKnowledgePriority =
            runCatching { OrionKnowledgePriority.valueOf(value.orEmpty()) }
                .getOrDefault(OrionKnowledgePriority.NORMAL)
    }
}

enum class OrionKnowledgePriority { LOW, NORMAL, HIGH, CRITICAL }
enum class OrionKnowledgeAcquisitionStatus { ACQUIRED, DELIVERED, PARTIAL, NOT_FOUND }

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

interface OrionKnowledgeInboxReader {
    fun read(agentId: String, query: String, limit: Int = 10): List<OrionKnowledgeItem>
}

object NoOpOrionKnowledgeDeliveryPort : OrionKnowledgeDeliveryPort {
    override fun deliver(agentId: String, item: OrionKnowledgeItem): Boolean = false
}

object NoOpOrionKnowledgeInboxReader : OrionKnowledgeInboxReader {
    override fun read(agentId: String, query: String, limit: Int): List<OrionKnowledgeItem> = emptyList()
}

/** Persists and reads a separate encrypted inbox entry for each intended agent. */
class OrionRepositoryKnowledgeInbox(private val repository: OrionKnowledgeRepository) :
    OrionKnowledgeDeliveryPort, OrionKnowledgeInboxReader {
    override fun deliver(agentId: String, item: OrionKnowledgeItem): Boolean {
        require(OrionKnowledgeRequest.isKnownAgentId(agentId)) {
            "La boîte de réception cible n'est pas une facette ORION enregistrée."
        }
        require(item.title.isNotBlank() && item.title.length <= 500)
        require(item.content.isNotBlank() && item.content.length <= 16_000)
        val inboxItem = item.copy(
            title = "[Inbox:$agentId] ${item.title}",
            source = "orion://inbox/$agentId/" + stableId(
                "${item.source.orEmpty()}|${item.title.trim()}|${item.content.trim()}"
            )
        )
        val alreadyDelivered = runCatching {
            repository.search(inboxItem.title, 50).any { it.source == inboxItem.source }
        }.getOrDefault(false)
        return alreadyDelivered || repository.save(inboxItem)
    }

    override fun read(agentId: String, query: String, limit: Int): List<OrionKnowledgeItem> {
        require(OrionKnowledgeRequest.isKnownAgentId(agentId)) {
            "La boîte de réception demandée n'est pas une facette ORION enregistrée."
        }
        require(query.isNotBlank() && query.length <= 4_000)
        return repository.search(query, (limit.coerceIn(1, 10) * 5).coerceAtMost(50))
            .filter { it.source?.startsWith("orion://inbox/$agentId/") == true }
            .take(limit.coerceIn(1, 10))
            .map { it.copy(title = it.title.removePrefix("[Inbox:$agentId] ")) }
    }

    private fun stableId(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

/** SESHAT retrieves locally first, then online, validates provenance and distributes targeted results. */
class OrionSeshatKnowledgeService(
    private val repository: OrionKnowledgeRepository,
    private val searchProvider: OrionSearchProvider,
    private val deliveryPort: OrionKnowledgeDeliveryPort = NoOpOrionKnowledgeDeliveryPort,
    private val onlineSearchAllowed: () -> Boolean = { false }
) {
    fun acquire(request: OrionKnowledgeRequest): OrionKnowledgeAcquisitionResult =
        acquireInternal(request, request.recipients)

    /**
     * Retrieves knowledge for a CORE-dispatched specialist task without
     * writing to any agent inbox. CORE receives the artifacts and governs
     * any subsequent inter-facet transfer.
     */
    internal fun acquireForCore(request: OrionKnowledgeRequest): OrionKnowledgeAcquisitionResult =
        acquireInternal(request, emptySet())

    private fun acquireInternal(
        request: OrionKnowledgeRequest,
        authorizedRecipients: Set<String>
    ): OrionKnowledgeAcquisitionResult {
        val notes = mutableListOf<String>()
        var searchedLocal = false
        val local = runCatching {
            repository.search(request.query, request.maxResults).also { searchedLocal = true }
        }
            .onFailure { notes += "local_repository_unavailable" }
            .getOrDefault(emptyList())
            .filter { isUsable(it) && it.source?.startsWith("orion://inbox/") != true }
            .distinctBy(::identity).take(request.maxResults)

        val needsOnline = local.size < request.maxResults
        val networkAllowed = needsOnline && runCatching { onlineSearchAllowed() }
            .onFailure { notes += "network_permission_unavailable" }
            .getOrDefault(false)
        val searchedOnline = needsOnline && networkAllowed
        if (needsOnline && !networkAllowed) notes += "online_search_not_permitted"
        val online = if (searchedOnline) {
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
        authorizedRecipients.sorted().forEach { recipient ->
            var delivered = 0
            acquired.forEach { item ->
                if (runCatching { deliveryPort.deliver(recipient, item) }.getOrDefault(false)) delivered++
            }
            if (delivered > 0) deliveryCounts[recipient] = delivered
        }

        val deliveredCount = deliveryCounts.values.sum()
        val expectedCount = acquired.size * authorizedRecipients.size
        val status = when {
            acquired.isEmpty() -> OrionKnowledgeAcquisitionStatus.NOT_FOUND
            authorizedRecipients.isEmpty() -> OrionKnowledgeAcquisitionStatus.ACQUIRED
            deliveredCount == expectedCount -> OrionKnowledgeAcquisitionStatus.DELIVERED
            else -> OrionKnowledgeAcquisitionStatus.PARTIAL
        }
        return OrionKnowledgeAcquisitionResult(
            status, acquired, deliveryCounts, searchedLocal, searchedOnline, notes.distinct()
        )
    }

    private fun isUsable(item: OrionKnowledgeItem): Boolean =
        item.title.isNotBlank() && item.content.isNotBlank() &&
            item.title.length <= 500 && item.content.length <= 16_000 &&
            (item.source == null || item.source.length <= 2_000)

    /**
     * Accept only structurally valid HTTPS references with a public-looking
     * DNS hostname. This is provenance hygiene, not a trust verdict: callers
     * must still assess the publisher and corroborate important claims.
     */
    private fun isHttpSource(source: String?): Boolean {
        if (source.isNullOrBlank() || source.length > 2_000) return false
        val uri = runCatching { URI(source.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            uri.rawUserInfo != null ||
            uri.isOpaque
        ) return false

        val host = uri.host?.trimEnd('.')?.lowercase() ?: return false
        if (host.isBlank() || '.' !in host) return false
        if (host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith(".local") || host.endsWith(".internal")
        ) return false

        // Do not accept literal IPv4/IPv6 addresses as source identities.
        // Search providers should return canonical publisher hostnames.
        val ipv4 = host.split(".").let { parts ->
                parts.size == 4 && parts.all { part ->
                    part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) &&
                        part.toIntOrNull()?.let { it in 0..255 } == true
                }
            }
        val ipv6 = host.contains(':') || host.startsWith("[")
        return !ipv4 && !ipv6
    }

    private fun identity(item: OrionKnowledgeItem): String {
        val source = item.source?.trim().orEmpty()
        if (source.isNotEmpty()) {
            val uri = runCatching { URI(source) }.getOrNull()
            if (uri != null && (uri.scheme.equals("https", true) || uri.scheme.equals("http", true))) {
                val host = uri.host?.lowercase()
                if (host != null) {
                    val port = if (uri.port == 443 && uri.scheme.equals("https", true) ||
                        uri.port == 80 && uri.scheme.equals("http", true)
                    ) -1 else uri.port
                    val normalized = runCatching {
                        URI(
                            uri.scheme.lowercase(),
                            null,
                            host,
                            port,
                            uri.path?.ifEmpty { "/" } ?: "/",
                            uri.query,
                            null
                        ).normalize().toASCIIString()
                    }.getOrNull()
                    if (normalized != null) return "source:$normalized"
                }
            }
            // Non-HTTP identifiers (library://, orion://, etc.) are opaque IDs;
            // preserve their path case rather than lowercasing meaningful data.
            return "source:$source"
        }

        val normalizedText = buildString {
            append(item.title.trim().lowercase().replace(Regex("\\s+"), " "))
            append('|')
            append(item.content.trim().lowercase().replace(Regex("\\s+"), " "))
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalizedText.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "content:$digest"
    }
}

/**
 * Immediate, evidence-backed knowledge request port for specialists blocked
 * by a real mission gap. Calling it always triggers local-first SESHAT acquisition.
 */
class OrionUrgentKnowledgeRequestRouter(
    private val service: OrionSeshatKnowledgeService,
    private val evidenceRecorder: OrionKnowledgeGapRecorder? = null,
    private val maxRequestsPerMission: Int = 3,
    private val requestStore: OrionKnowledgeGapStore? = evidenceRecorder as? OrionKnowledgeGapStore
) {
    private val missionBudget = LinkedHashMap<String, Pair<Int, Long>>()

    init {
        require(maxRequestsPerMission in 1..5)
    }

    private fun reserveMissionRequest(missionId: String, agentId: String) {
        val now = System.currentTimeMillis()
        val persistentStore = requestStore
        if (persistentStore != null) {
            val reserved = persistentStore.reserveUrgentBudget(
                missionId = missionId,
                agentId = agentId,
                nowMillis = now,
                maxRequests = maxRequestsPerMission,
                windowMillis = 10L * 60 * 1_000L
            )
            if (reserved != null) {
                check(reserved) { "Budget de demandes urgentes SESHAT épuisé pour cette mission." }
                return
            }
        }
        val budgetKey = "$missionId|$agentId"
        synchronized(missionBudget) {
            val iterator = missionBudget.entries.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().value.second > 10L * 60 * 1_000L) iterator.remove()
            }
            val current = missionBudget[budgetKey]
            check((current?.first ?: 0) < maxRequestsPerMission) {
                "Budget de demandes urgentes SESHAT épuisé pour cette mission."
            }
            missionBudget.remove(budgetKey)
            missionBudget[budgetKey] = ((current?.first ?: 0) + 1) to now
            while (missionBudget.size > 1_000) {
                val oldest = missionBudget.keys.firstOrNull() ?: break
                missionBudget.remove(oldest)
            }
        }
    }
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
        require(missionId.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "Identifiant de mission invalide." }
        require(reason.isNotBlank() && reason.length <= 500) { "Une justification réelle est obligatoire." }
        require(recipients == setOf(requesterAgentId)) {
            "Une demande urgente ne peut distribuer des connaissances qu'au demandeur ; CORE gouverne les transferts inter-facettes."
        }
        val request = OrionKnowledgeRequest(
            requesterAgentId = requesterAgentId,
            query = query,
            domain = domain,
            need = "Demande urgente pour la mission $missionId : $reason",
            priority = if (critical) OrionKnowledgePriority.CRITICAL else OrionKnowledgePriority.HIGH,
            recipients = recipients,
            maxResults = maxResults
        )
        reserveMissionRequest(missionId, requesterAgentId)
        val result = service.acquire(request)
        val additionalNotes = mutableListOf<String>()
        if (result.items.isEmpty()) {
            val recorded = runCatching {
                evidenceRecorder?.record(
                    requesterAgentId,
                    missionId,
                    OrionKnowledgeGapSignal(query, domain, reason, blocking = true)
                )
                evidenceRecorder != null
            }.getOrDefault(false)
            if (evidenceRecorder != null && !recorded) {
                additionalNotes += "urgent_gap_evidence_persistence_failed"
            }
        }
        if (result.status != OrionKnowledgeAcquisitionStatus.DELIVERED) {
            val requestId = MessageDigest.getInstance("SHA-256")
                .digest("$requesterAgentId|$missionId|${query.trim().lowercase()}".toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val queued = runCatching {
                val store = requestStore ?: return@runCatching false
                store.saveRequest(
                    OrionKnowledgeGapRequestRecord(
                        requestId = requestId,
                        agentId = requesterAgentId,
                        query = query.trim().take(4_000),
                        domain = domain.trim().take(120),
                        need = reason.trim().take(500),
                        priority = if (critical) OrionKnowledgePriority.CRITICAL else OrionKnowledgePriority.HIGH,
                        missionIds = setOf(missionId),
                        createdAtMillis = System.currentTimeMillis()
                    )
                )
                true
            }.getOrDefault(false)
            if (!queued) additionalNotes += "urgent_request_queue_unavailable"
        }
        return if (additionalNotes.isEmpty()) result
        else result.copy(notes = (result.notes + additionalNotes).distinct())
    }
}

/** Exposes SESHAT acquisition through the same permission-gated CORE registry. */
object OrionSeshatCapabilities {
    const val ACQUIRE_ID = "seshat.acquire"
    const val URGENT_ID = "seshat.urgent"

    // Generic capability calls originate from the host/CORE, not an authenticated
    // specialist task. Agent identity and routing must never come from model arguments.
    private const val CORE_REQUESTER_AGENT_ID = "orion"

    private fun requireCoreOwnedRouting(args: Map<String, String>) {
        require("requester_agent_id" !in args && "recipients" !in args) {
            "L'identité du demandeur et les destinataires sont déterminés par CORE."
        }
    }

    fun register(
        registry: OrionCapabilityRegistry,
        service: OrionSeshatKnowledgeService,
        urgentRouter: OrionUrgentKnowledgeRequestRouter
    ): Map<String, Boolean> {
        // Local-first retrieval and durable queueing work offline. The service's
        // onlineSearchAllowed gate checks NETWORK separately before any web call.
        // SESHAT operates on the knowledge repository and its targeted inboxes;
        // it must not inherit access to the user's personal-memory domain.
        val permissions = setOf(
            OrionCapabilityPermission.READ_KNOWLEDGE,
            OrionCapabilityPermission.WRITE_KNOWLEDGE
        )
        return mapOf(
            ACQUIRE_ID to registry.register(
                OrionCapabilityDescriptor(
                    ACQUIRE_ID,
                    "Rechercher et distribuer des connaissances via SESHAT",
                    requiredPermissions = permissions
                )
            ) { args ->
                requireCoreOwnedRouting(args)
                val request = OrionKnowledgeRequest(
                    requesterAgentId = CORE_REQUESTER_AGENT_ID,
                    query = required(args, "query"),
                    domain = args["domain"]?.take(120) ?: "general",
                    need = args["need"]?.take(500) ?: "Demande de connaissance",
                    priority = priority(args["priority"]),
                    recipients = setOf(CORE_REQUESTER_AGENT_ID),
                    maxResults = args["max_results"]?.toIntOrNull() ?: 5
                )
                encodeResult(service.acquire(request))
            },
            URGENT_ID to registry.register(
                OrionCapabilityDescriptor(
                    URGENT_ID,
                    "Soumettre une demande urgente de connaissance justifiée",
                    requiredPermissions = permissions
                )
            ) { args ->
                requireCoreOwnedRouting(args)
                val result = urgentRouter.request(
                    requesterAgentId = CORE_REQUESTER_AGENT_ID,
                    missionId = required(args, "mission_id"),
                    query = required(args, "query"),
                    domain = args["domain"]?.take(120) ?: "general",
                    reason = required(args, "reason"),
                    recipients = setOf(CORE_REQUESTER_AGENT_ID),
                    critical = args["critical"]?.toBooleanStrictOrNull() ?: false,
                    maxResults = args["max_results"]?.toIntOrNull() ?: 5
                )
                encodeResult(result)
            }
        )
    }

    private fun required(args: Map<String, String>, key: String): String =
        args[key]?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Argument obligatoire : $key")

    private fun priority(value: String?): OrionKnowledgePriority =
        runCatching { OrionKnowledgePriority.valueOf(value ?: "NORMAL") }
            .getOrDefault(OrionKnowledgePriority.NORMAL)

    private fun encodeResult(result: OrionKnowledgeAcquisitionResult): Map<String, String> =
        buildMap {
            put("status", result.status.name)
            put("items_count", result.items.size.toString())
            put("searched_local", result.searchedLocal.toString())
            put("searched_online", result.searchedOnline.toString())
            put("delivered_to", result.deliveredTo.entries.joinToString(",") { "${it.key}:${it.value}" })
            put("notes", result.notes.take(8).joinToString("; ").take(800))
            result.items.take(5).forEachIndexed { index, item ->
                put("item_${index}_title", item.title.take(240))
                put("item_${index}_content", item.content.take(1_200))
                put("item_${index}_source", item.source?.take(2_048) ?: "")
            }
        }
}
