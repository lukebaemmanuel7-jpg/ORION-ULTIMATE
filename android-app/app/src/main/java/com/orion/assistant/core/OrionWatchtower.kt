package com.orion.assistant.core

import java.net.URI
import java.security.MessageDigest
import java.util.UUID

data class OrionWatchEntry(
    val id: String,
    val topic: String,
    val url: String,
    val intervalMillis: Long,
    val createdAtMillis: Long,
    val lastCheckedAtMillis: Long? = null,
    val lastContentHash: String? = null,
    val lastTitle: String? = null,
    val lastPreview: String? = null
)

data class OrionWatchSnapshot(
    val sourceUrl: String,
    val title: String,
    val content: String
)

enum class OrionWatchCheckState { BASELINE_RECORDED, UNCHANGED, CHANGED }

data class OrionWatchCheckResult(
    val watchId: String,
    val state: OrionWatchCheckState,
    val checkedAtMillis: Long,
    val title: String,
    val preview: String
)

interface OrionWatchStore {
    fun findById(id: String): OrionWatchEntry?
    fun findByUrl(url: String): OrionWatchEntry?
    fun list(): List<OrionWatchEntry>
    fun save(entry: OrionWatchEntry)
    fun remove(id: String): Boolean
}

/** In-memory adapter for tests and previews. Production must inject a persistent adapter. */
class InMemoryOrionWatchStore : OrionWatchStore {
    private val entries = linkedMapOf<String, OrionWatchEntry>()

    @Synchronized override fun findById(id: String) = entries[id]
    @Synchronized override fun findByUrl(url: String) = entries.values.firstOrNull { it.url == url }
    @Synchronized override fun list() = entries.values.toList()
    @Synchronized override fun save(entry: OrionWatchEntry) { entries[entry.id] = entry }
    @Synchronized override fun remove(id: String) = entries.remove(id) != null
}

/**
 * Safe, deterministic change-tracking core. Network fetching and scheduling are
 * deliberately injected by the host; this class never opens arbitrary URLs.
 */
class OrionWatchtowerEngine(
    private val store: OrionWatchStore,
    private val minimumIntervalMillis: Long = 15 * 60 * 1_000L,
    private val maximumIntervalMillis: Long = 30 * 24 * 60 * 60 * 1_000L,
    private val maximumSnapshotCharacters: Int = 100_000,
    private val previewCharacters: Int = 600
) {
    init {
        require(minimumIntervalMillis >= 60_000L)
        require(maximumIntervalMillis >= minimumIntervalMillis)
        require(maximumSnapshotCharacters in 1_000..1_000_000)
        require(previewCharacters in 100..2_000)
    }

    fun addWatch(
        url: String,
        topic: String,
        intervalMillis: Long = 24 * 60 * 60 * 1_000L,
        nowMillis: Long = System.currentTimeMillis()
    ): OrionWatchEntry {
        val normalizedUrl = normalizePublicHttpsUrl(url)
        val cleanTopic = topic.trim()
        require(cleanTopic.isNotEmpty() && cleanTopic.length <= 240) { "Le sujet de veille est invalide." }
        require(intervalMillis in minimumIntervalMillis..maximumIntervalMillis) {
            "L'intervalle doit être compris entre 15 minutes et 30 jours."
        }
        val existing = store.findByUrl(normalizedUrl)
        if (existing != null) return existing
        val entry = OrionWatchEntry(
            id = UUID.randomUUID().toString(),
            topic = cleanTopic,
            url = normalizedUrl,
            intervalMillis = intervalMillis,
            createdAtMillis = nowMillis
        )
        store.save(entry)
        return entry
    }

    fun dueWatches(nowMillis: Long = System.currentTimeMillis()): List<OrionWatchEntry> =
        store.list().filter { entry ->
            val lastCheck = entry.lastCheckedAtMillis
            lastCheck == null || nowMillis - lastCheck >= entry.intervalMillis
        }

    fun recordSnapshot(
        watchId: String,
        snapshot: OrionWatchSnapshot,
        nowMillis: Long = System.currentTimeMillis()
    ): OrionWatchCheckResult {
        val entry = store.findById(watchId) ?: throw IllegalArgumentException("Veille inconnue.")
        val sourceUrl = normalizePublicHttpsUrl(snapshot.sourceUrl)
        require(sourceUrl == entry.url) { "La source reçue ne correspond pas à la veille enregistrée." }
        require(snapshot.title.isNotBlank()) { "Le titre de la page est vide." }
        require(snapshot.content.isNotBlank() && snapshot.content.length <= maximumSnapshotCharacters) {
            "Le contenu reçu est vide ou dépasse la limite."
        }
        val normalizedContent = snapshot.content.trim().replace(Regex("\\s+"), " ")
        val normalizedTitle = snapshot.title.trim().replace(Regex("\\s+"), " ")
        val hash = sha256(normalizedTitle + "\n" + normalizedContent)
        val preview = normalizedContent.take(previewCharacters)
        val state = when {
            entry.lastContentHash == null -> OrionWatchCheckState.BASELINE_RECORDED
            entry.lastContentHash == hash -> OrionWatchCheckState.UNCHANGED
            else -> OrionWatchCheckState.CHANGED
        }
        store.save(
            entry.copy(
                lastCheckedAtMillis = nowMillis,
                lastContentHash = hash,
                lastTitle = snapshot.title.trim().take(240),
                lastPreview = preview
            )
        )
        return OrionWatchCheckResult(
            watchId = watchId,
            state = state,
            checkedAtMillis = nowMillis,
            title = snapshot.title.trim().take(240),
            preview = preview
        )
    }

    fun removeWatch(id: String): Boolean = store.remove(id)

    fun listWatches(): List<OrionWatchEntry> = store.list()


    private fun normalizePublicHttpsUrl(value: String): String {
        require(value.length in 9..2_048) { "URL invalide." }
        val uri = runCatching { URI(value.trim()).normalize() }
            .getOrElse { throw IllegalArgumentException("URL invalide.") }
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
        require(scheme == "https" && host != null) { "Seules les URL HTTPS publiques sont acceptées." }
        require(uri.userInfo == null && uri.rawFragment == null) { "Identifiants et fragments URL interdits." }
        require(uri.port == -1 || uri.port == 443) { "Port non standard interdit pour la veille." }
        require(
            !host.equals("localhost", true) &&
                !host.endsWith(".localhost") &&
                !host.endsWith(".local") &&
                !host.endsWith(".internal") &&
                !host.endsWith(".")
        ) {
            "Les adresses locales ne peuvent pas être surveillées."
        }
        require(!host.matches(Regex("[0-9.]+")) && !host.contains(":")) {
            "Les adresses IP directes ne sont pas acceptées."
        }
        require(host.contains('.') && host.length <= 253) { "Nom d'hôte public invalide." }
        val path = uri.path?.takeIf { it.isNotEmpty() } ?: "/"
        return URI("https", null, host, -1, path, uri.query, null).toASCIIString()
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
}

fun interface OrionWatchtowerSnapshotProvider {
    /**
     * Fetch one registered public source and return its normalized readable content.
     * Host adapters must enforce time/size limits and revalidate DNS plus every
     * redirect to prevent access to loopback, private or link-local destinations.
     */
    fun fetch(entry: OrionWatchEntry): OrionWatchSnapshot
}

data class OrionWatchtowerBatchResult(
    val checked: List<OrionWatchCheckResult>,
    val failures: Map<String, String>
) {
    val changed: List<OrionWatchCheckResult>
        get() = checked.filter { it.state == OrionWatchCheckState.CHANGED }
}

/** Background-host entry point. The caller owns scheduling and notifications. */
class OrionWatchtowerCheckCoordinator(
    private val engine: OrionWatchtowerEngine,
    private val maxChecksPerRun: Int = 20
) {
    init {
        require(maxChecksPerRun in 1..100)
    }

    fun checkDue(
        provider: OrionWatchtowerSnapshotProvider,
        nowMillis: Long = System.currentTimeMillis(),
        force: Boolean = false
    ): OrionWatchtowerBatchResult {
        val checked = mutableListOf<OrionWatchCheckResult>()
        val failures = linkedMapOf<String, String>()
        val candidates = if (force) engine.listWatches() else engine.dueWatches(nowMillis)
        candidates.take(maxChecksPerRun).forEach { entry ->
            try {
                val snapshot = provider.fetch(entry)
                checked += engine.recordSnapshot(entry.id, snapshot, nowMillis)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException("La vérification Watchtower a été interrompue.")
            } catch (error: Exception) {
                failures[entry.id] = error.message?.take(240) ?: "watch_fetch_failed"
            }
        }
        return OrionWatchtowerBatchResult(checked.toList(), failures.toMap())
    }
}

/** CORE capabilities for managing the persistent Watchtower watchlist. */
object OrionWatchtowerCapabilities {
const val LIST_ID = "watch.list"
const val ADD_ID = "watch.add"
const val REMOVE_ID = "watch.remove"
const val DUE_ID = "watch.due"

fun register(
    registry: OrionCapabilityRegistry,
    engine: OrionWatchtowerEngine
): Map<String, Boolean> = mapOf(
    LIST_ID to registry.register(
        OrionCapabilityDescriptor(
            LIST_ID,
            "Lister les sources suivies par Watchtower",
            requiredPermissions = setOf(OrionCapabilityPermission.READ_MEMORY)
        )
    ) {
        val entries = engine.listWatches()
        val returned = entries.take(7)
        buildMap {
            put("count", entries.size.toString())
            put("returned_count", returned.size.toString())
            returned.forEachIndexed { index, entry ->
                put("watch_${index}_id", entry.id)
                put("watch_${index}_topic", entry.topic)
                put("watch_${index}_url", entry.url)
                put("watch_${index}_last_checked", entry.lastCheckedAtMillis?.toString() ?: "never")
            }
        }
    },
    ADD_ID to registry.register(
        OrionCapabilityDescriptor(
            ADD_ID,
            "Ajouter une source publique à la veille",
            requiredPermissions = setOf(OrionCapabilityPermission.WRITE_MEMORY)
        )
    ) { args ->
        val url = args["url"]?.trim().orEmpty()
        val topic = args["topic"]?.trim().orEmpty()
        require(url.isNotEmpty() && topic.isNotEmpty()) { "URL et sujet obligatoires." }
        val interval = args["interval_minutes"]?.toLongOrNull()?.let {
            Math.multiplyExact(it, 60_000L)
        } ?: 24 * 60 * 60 * 1_000L
        val entry = engine.addWatch(url, topic, interval)
        mapOf("id" to entry.id, "topic" to entry.topic, "url" to entry.url)
    },
    REMOVE_ID to registry.register(
        OrionCapabilityDescriptor(
            REMOVE_ID,
            "Retirer une source de la veille",
            requiredPermissions = setOf(OrionCapabilityPermission.WRITE_MEMORY),
            destructive = true
        )
    ) { args ->
        val id = args["id"]?.trim().orEmpty()
        require(id.isNotEmpty()) { "Identifiant de veille obligatoire." }
        if (!engine.removeWatch(id)) throw IllegalArgumentException("Veille inconnue.")
        mapOf("removed" to "true", "id" to id)
    },
    DUE_ID to registry.register(
        OrionCapabilityDescriptor(
            DUE_ID,
            "Lister les sources dont la vérification est échue",
            requiredPermissions = setOf(OrionCapabilityPermission.READ_MEMORY)
        )
    ) {
        val due = engine.dueWatches()
        mapOf(
            "count" to due.size.toString(),
            "watch_ids" to due.joinToString(",") { it.id }
        )
    }
)
}


