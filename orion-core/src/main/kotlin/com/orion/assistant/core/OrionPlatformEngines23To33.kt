package com.orion.assistant.core

import java.security.MessageDigest

// POINT 23 — Plugin Engine: declarative, allow-listed plugins; no downloaded code execution.
enum class OrionPluginPermission { MEMORY_READ, MEMORY_WRITE_EXPLICIT, WEB_READ, DOCUMENT_READ_SELECTED, NOTIFY, DEVICE_STATUS }
data class OrionPluginManifest(
    val id: String, val version: String, val minCoreVersion: String,
    val permissions: Set<OrionPluginPermission>, val entrypoint: String,
    val publisher: String, val enabledByDefault: Boolean = false
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
        require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")))
        require(minCoreVersion.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")))
        require(permissions.size <= OrionPluginPermission.entries.size)
        require(entrypoint.matches(Regex("[a-z][a-z0-9_.-]{1,95}")))
        require(publisher.isNotBlank() && publisher.length <= 120)
    }
}
class OrionPluginRegistry(manifests: List<OrionPluginManifest>) {
    private val plugins: Map<String, OrionPluginManifest>
    init {
        require(manifests.size <= 256)
        require(manifests.map { it.id }.distinct().size == manifests.size)
        plugins = manifests.associateBy { it.id }
    }
    fun find(id: String): OrionPluginManifest? = plugins[id]
    fun list(): List<OrionPluginManifest> = plugins.values.sortedBy { it.id }
    fun grant(id: String, requested: Set<OrionPluginPermission>, userApproved: Boolean): Set<OrionPluginPermission> {
        val plugin = plugins[id] ?: return emptySet()
        if (!userApproved || requested.isEmpty() || !plugin.permissions.containsAll(requested)) return emptySet()
        return requested.toSet()
    }
}

// POINT 24 — Update Engine: metadata verification is separate from installation.
// This engine only plans safe transitions; platform installers must perform actual signed installation.
data class OrionUpdateManifest(
    val version: String, val minCoreVersion: String, val platform: String,
    val artifactSize: Long, val sha256: String, val signatureVerified: Boolean
) {
    init {
        require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")))
        require(minCoreVersion.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")))
        require(platform.matches(Regex("[A-Za-z0-9_.-]{2,40}")))
        require(artifactSize > 0)
        require(sha256.matches(Regex("[a-fA-F0-9]{64}")))
    }
}
enum class OrionUpdateDecision { READY, ALREADY_CURRENT, DOWNGRADE_BLOCKED, SIGNATURE_INVALID, PLATFORM_MISMATCH, CORE_TOO_OLD, SIZE_LIMIT }
object OrionUpdateEngine {
    fun assess(currentVersion: String, coreVersion: String, platform: String, update: OrionUpdateManifest): OrionUpdateDecision {
        if (!update.signatureVerified) return OrionUpdateDecision.SIGNATURE_INVALID
        if (update.platform != platform) return OrionUpdateDecision.PLATFORM_MISMATCH
        if (update.artifactSize > 2L * 1024 * 1024 * 1024) return OrionUpdateDecision.SIZE_LIMIT
        if (!currentVersion.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")) || !coreVersion.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) return OrionUpdateDecision.CORE_TOO_OLD
        if (compareVersion(coreVersion, update.minCoreVersion) < 0) return OrionUpdateDecision.CORE_TOO_OLD
        val cmp = compareVersion(update.version, currentVersion)
        return when {
            cmp == 0 -> OrionUpdateDecision.ALREADY_CURRENT
            cmp < 0 -> OrionUpdateDecision.DOWNGRADE_BLOCKED
            update.artifactSize > 2L * 1024 * 1024 * 1024 -> OrionUpdateDecision.SIZE_LIMIT
            else -> OrionUpdateDecision.READY
        }
    }
    private fun compareVersion(a: String, b: String): Int {
        fun parts(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
        val x = parts(a); val y = parts(b)
        for (i in 0..2) { val c = x[i].compareTo(y[i]); if (c != 0) return c }
        return 0
    }
    fun verifySha256(bytes: ByteArray, expected: String): Boolean {
        if (bytes.size.toLong() > 2L * 1024 * 1024 * 1024) return false
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(actual.toByteArray(), expected.lowercase().toByteArray())
    }
}

// POINT 25 — Backup Engine: plan only; no backup is deleted or overwritten implicitly.
data class OrionBackupSnapshot(val id: String, val createdAt: Long, val bytes: Long, val verified: Boolean, val pinned: Boolean = false)
data class OrionBackupPlan(val keepIds: Set<String>, val pruneCandidates: Set<String>, val quarantineIds: Set<String>, val bytesToFree: Long)
object OrionBackupEngine {
    fun plan(snapshots: List<OrionBackupSnapshot>, maxCount: Int, maxBytes: Long): OrionBackupPlan {
        require(maxCount in 1..1000 && maxBytes >= 0)
        require(snapshots.size <= 10_000)
        require(snapshots.map { it.id }.distinct().size == snapshots.size)
        require(snapshots.all { it.id.isNotBlank() && it.createdAt > 0 && it.bytes >= 0 })
        val quarantine = snapshots.filterNot { it.verified }.map { it.id }.toSet()
        val ordered = snapshots.filter { it.verified }.sortedWith(compareByDescending<OrionBackupSnapshot> { it.pinned }.thenByDescending { it.createdAt })
        val keep = linkedSetOf<String>()
        var bytes = 0L
        for (s in ordered) {
            val fits = keep.size < maxCount && s.bytes <= maxBytes - bytes
            if (s.pinned || fits) {
                keep += s.id
                bytes = if (Long.MAX_VALUE - bytes < s.bytes) Long.MAX_VALUE else bytes + s.bytes
            }
        }
        val prune = ordered.map { it.id }.filterNot { it in keep }.toSet()
        val freed = snapshots.filter { it.id in prune }.fold(0L) { total, item -> if (Long.MAX_VALUE - total < item.bytes) Long.MAX_VALUE else total + item.bytes }
        return OrionBackupPlan(keep, prune, quarantine, freed)
    }
}

// POINT 26 — Resource Manager: bounded reservations against a conservative runtime budget.
enum class OrionResourceKind { MODEL, OCR, DOCUMENT_IMPORT, INDEXING, SYNC, BACKUP, OTHER }
data class OrionResourceLease(val id: String, val kind: OrionResourceKind, val reservedBytes: Long, val expiresAt: Long)
class OrionResourceManager(private val profile: RuntimeCapabilityProfile, private val now: () -> Long = System::currentTimeMillis) {
    private val leases = linkedMapOf<String, OrionResourceLease>()
    private val budget: Long = if (!profile.hasKnownRam || profile.lowMemory || profile.thermalSeverity >= 3) 0L
        else (profile.availableRamBytes.coerceAtMost(profile.totalRamBytes) - maxOf(384L * 1024 * 1024, profile.totalRamBytes / 10)).coerceAtLeast(0L)
    @Synchronized fun reserve(id: String, kind: OrionResourceKind, bytes: Long, ttlMillis: Long = 60_000): OrionResourceLease? {
        purgeExpired()
        if (!id.matches(Regex("[A-Za-z0-9_.:-]{8,100}")) || bytes <= 0 || ttlMillis !in 1_000..3_600_000 || bytes > budget) return null
        if (id in leases || leases.values.any { it.kind == kind && it.id == id }) return null
        val used = leases.values.sumOf { it.reservedBytes }
        if (bytes > budget - used) return null
        val expiry = runCatching { Math.addExact(now(), ttlMillis) }.getOrNull() ?: return null
        return OrionResourceLease(id, kind, bytes, expiry).also { leases[id] = it }
    }
    @Synchronized fun release(id: String): Boolean = leases.remove(id) != null
    @Synchronized fun currentLeases(): List<OrionResourceLease> { purgeExpired(); return leases.values.toList() }
    private fun purgeExpired() { val t = now(); leases.entries.removeAll { it.value.expiresAt <= t } }
    fun budgetBytes(): Long = budget
}

// POINT 27 — Notification Engine: deduplicated, bounded, expiring notifications.
enum class OrionNotificationPriority { LOW, NORMAL, HIGH, URGENT }
data class OrionNotification(val id: String, val title: String, val message: String, val priority: OrionNotificationPriority, val createdAt: Long, val expiresAt: Long, val deduplicationKey: String)
class OrionNotificationEngine(private val now: () -> Long = System::currentTimeMillis, private val capacity: Int = 256) {
    private val queue = linkedMapOf<String, OrionNotification>()
    init { require(capacity in 1..4096) }
    @Synchronized fun enqueue(n: OrionNotification): Boolean {
        purge()
        if (!n.id.matches(Regex("[A-Za-z0-9_.:-]{1,100}")) || n.title.isBlank() || n.title.length > 120 ||
            n.message.length > 2000 || n.createdAt <= 0 || n.expiresAt <= n.createdAt ||
            n.expiresAt - n.createdAt > 30L * 24 * 60 * 60 * 1000 || n.deduplicationKey.length !in 1..160) return false
        if (queue.containsKey(n.id) || queue.values.any { it.deduplicationKey == n.deduplicationKey }) return false
        if (queue.size >= capacity) {
            val victim = queue.values.filter { it.priority.ordinal < n.priority.ordinal }.minByOrNull { it.createdAt } ?: return false
            queue.remove(victim.id)
        }
        queue[n.id] = n
        return true
    }
    @Synchronized fun drain(limit: Int = minOf(32, capacity)): List<OrionNotification> {
        require(limit in 1..capacity); purge()
        val result = queue.values.sortedWith(compareByDescending<OrionNotification> { it.priority.ordinal }.thenBy { it.createdAt }).take(limit)
        result.forEach { queue.remove(it.id) }
        return result
    }
    @Synchronized fun cancel(id: String): Boolean = queue.remove(id) != null
    private fun purge() { val t = now(); queue.entries.removeAll { it.value.expiresAt <= t } }
}

// POINT 28 — Event Engine: typed, bounded in-process event channel; no arbitrary callbacks persisted.
data class OrionEvent(val type: String, val source: String, val occurredAt: Long, val correlationId: String, val attributes: Map<String, String> = emptyMap())
class OrionEventEngine(private val capacity: Int = 512) {
    private val events = ArrayDeque<OrionEvent>()
    init { require(capacity in 1..8192) }
    @Synchronized fun publish(event: OrionEvent): Boolean {
        if (!event.type.matches(Regex("[A-Z][A-Z0-9_.]{1,63}")) || event.source.isBlank() || event.source.length > 80 ||
            event.occurredAt <= 0 || event.correlationId.length !in 8..100 || event.attributes.size > 24 ||
            event.attributes.any { (k,v) -> !k.matches(Regex("[a-z][a-z0-9_]{0,39}")) || v.length > 500 }) return false
        if (events.size >= capacity) events.removeFirst()
        events.addLast(event.copy(attributes = event.attributes.toMap()))
        return true
    }
    @Synchronized fun poll(limit: Int = minOf(64, capacity)): List<OrionEvent> {
        require(limit in 1..capacity)
        return buildList { repeat(minOf(limit, events.size)) { add(events.removeFirst()) } }
    }
}

// POINT 29 — Workflow Engine: DAG validation and deterministic plan; execution is delegated to allow-listed handlers.
data class OrionWorkflowStep(val id: String, val capability: String, val dependsOn: Set<String> = emptySet(), val requiresConfirmation: Boolean = false)
data class OrionWorkflowPlan(val valid: Boolean, val orderedSteps: List<OrionWorkflowStep>, val errors: List<String>)
object OrionWorkflowEngine {
    const val MAX_STEPS = 128
    fun plan(steps: List<OrionWorkflowStep>, allowedCapabilities: Set<String>): OrionWorkflowPlan {
        val errors = mutableListOf<String>()
        if (steps.isEmpty() || steps.size > MAX_STEPS) return OrionWorkflowPlan(false, emptyList(), listOf("Nombre d'étapes hors limites."))
        if (steps.map { it.id }.distinct().size != steps.size) errors += "Identifiants d'étape dupliqués."
        steps.forEach { s ->
            if (!s.id.matches(Regex("[a-zA-Z0-9_.-]{1,64}"))) errors += "Identifiant invalide: ${s.id}"
            if (s.capability !in allowedCapabilities) errors += "Capacité non autorisée: ${s.capability}"
            if (s.dependsOn.size > MAX_STEPS) errors += "Trop de dépendances pour ${s.id}"
            if (s.id in s.dependsOn) errors += "Dépendance circulaire: ${s.id}"
            if (s.dependsOn.any { d -> steps.none { it.id == d } }) errors += "Dépendance inconnue pour ${s.id}"
        }
        if (errors.isNotEmpty()) return OrionWorkflowPlan(false, emptyList(), errors)
        val byId = steps.associateBy { it.id }; val remaining = steps.associate { it.id to it.dependsOn.toMutableSet() }.toMutableMap()
        val ordered = mutableListOf<OrionWorkflowStep>()
        while (remaining.isNotEmpty()) {
            val ready = remaining.filterValues { it.isEmpty() }.keys.sorted()
            if (ready.isEmpty()) return OrionWorkflowPlan(false, emptyList(), listOf("Cycle de dépendances détecté."))
            ready.forEach { id -> ordered += byId.getValue(id); remaining.remove(id); remaining.values.forEach { it.remove(id) } }
        }
        return OrionWorkflowPlan(true, ordered, emptyList())
    }
}

// POINT 30 — Identity Engine: local identities and scoped roles; no implicit elevation.
enum class OrionIdentityRole { OWNER, OPERATOR, STANDARD, GUEST }
enum class OrionIdentityPermission { READ_PUBLIC, READ_PERSONAL, WRITE_PERSONAL_EXPLICIT, MANAGE_PLUGINS, MANAGE_UPDATES, MANAGE_BACKUPS, MANAGE_IDENTITIES, DEVICE_CONTROL }
data class OrionIdentity(val id: String, val displayName: String, val role: OrionIdentityRole, val enabled: Boolean, val authenticated: Boolean = false)
object OrionIdentityEngine {
    private val grants = mapOf(
        OrionIdentityRole.OWNER to OrionIdentityPermission.entries.toSet(),
        OrionIdentityRole.OPERATOR to setOf(OrionIdentityPermission.READ_PUBLIC, OrionIdentityPermission.READ_PERSONAL, OrionIdentityPermission.WRITE_PERSONAL_EXPLICIT, OrionIdentityPermission.MANAGE_BACKUPS),
        OrionIdentityRole.STANDARD to setOf(OrionIdentityPermission.READ_PUBLIC, OrionIdentityPermission.READ_PERSONAL),
        OrionIdentityRole.GUEST to setOf(OrionIdentityPermission.READ_PUBLIC)
    )
    fun can(identity: OrionIdentity?, permission: OrionIdentityPermission): Boolean =
        identity != null && identity.authenticated && identity.enabled && identity.id.matches(Regex("[A-Za-z0-9_.:-]{8,100}")) &&
            identity.displayName.isNotBlank() && identity.displayName.length <= 80 && permission in grants.getValue(identity.role)
}

// POINT 31 — API Gateway: local route registry, bounded payloads, explicit authentication and rate limiting.
data class OrionApiRoute(val method: String, val path: String, val requiredPermission: OrionIdentityPermission, val maxBodyBytes: Int, val enabled: Boolean = true)
enum class OrionApiDecision { ALLOW, ROUTE_NOT_FOUND, METHOD_NOT_ALLOWED, AUTH_REQUIRED, FORBIDDEN, RATE_LIMITED, BODY_TOO_LARGE, DISABLED }
class OrionApiGateway(routes: List<OrionApiRoute>, private val maxRequestsPerMinute: Int = 60, private val now: () -> Long = System::currentTimeMillis) {
    private val routeMap: Map<String, OrionApiRoute>
    private val requests = linkedMapOf<String, ArrayDeque<Long>>()
    init {
        require(routes.size <= 512 && maxRequestsPerMinute in 1..120)
        require(routes.map { it.method.uppercase() + " " + it.path }.distinct().size == routes.size)
        routes.forEach { require(it.method in setOf("GET","POST","PUT","DELETE") && it.path.length in 2..256 && it.path.startsWith("/") && !it.path.contains("..") && it.maxBodyBytes in 0..(2*1024*1024)) }
        routeMap = routes.associateBy { it.method.uppercase() + " " + it.path }
    }
    @Synchronized fun authorize(method: String, path: String, bodyBytes: Int, identity: OrionIdentity?, correlationId: String): OrionApiDecision {
        val normalizedMethod = method.uppercase()
        if (normalizedMethod !in setOf("GET","POST","PUT","DELETE") || path.length !in 2..256 || !path.startsWith("/") || path.contains("..")) return OrionApiDecision.ROUTE_NOT_FOUND
        val route = routeMap[normalizedMethod + " " + path]
            ?: return if (routeMap.values.any { it.path == path }) {
                OrionApiDecision.METHOD_NOT_ALLOWED
            } else {
                OrionApiDecision.ROUTE_NOT_FOUND
            }
        if (!route.enabled) return OrionApiDecision.DISABLED
        if (bodyBytes < 0 || bodyBytes > route.maxBodyBytes) return OrionApiDecision.BODY_TOO_LARGE
        if (identity == null) return OrionApiDecision.AUTH_REQUIRED
        if (!OrionIdentityEngine.can(identity, route.requiredPermission)) return OrionApiDecision.FORBIDDEN
        if (!correlationId.matches(Regex("[A-Za-z0-9_.:-]{8,100}"))) return OrionApiDecision.AUTH_REQUIRED
        val key = identity.id
        if (key !in requests && requests.size >= 1024) requests.remove(requests.keys.first())
        val window = requests.getOrPut(key) { ArrayDeque() }; val t = now()
        while (window.isNotEmpty() && window.first() <= t - 60_000) window.removeFirst()
        if (window.size >= maxRequestsPerMinute) return OrionApiDecision.RATE_LIMITED
        window.addLast(t)
        return OrionApiDecision.ALLOW
    }
}

// POINT 32 — Recovery Engine: classify and recommend non-destructive recovery; never auto-delete user data.
enum class OrionFailureKind { NETWORK, MODEL_LOAD, LOW_MEMORY, STORAGE_FULL, CORRUPT_INDEX, PERMISSION_REVOKED, UNKNOWN }
enum class OrionRecoveryAction { RETRY_WITH_BACKOFF, FALLBACK_OFFLINE, UNLOAD_MODEL, REDUCE_CONTEXT, REBUILD_INDEX_FROM_SOURCE, REQUEST_PERMISSION, FREE_SPACE_GUIDED, REPORT_AND_STOP }
data class OrionRecoveryPlan(val actions: List<OrionRecoveryAction>, val requiresUserAction: Boolean, val preservesUserData: Boolean = true)
object OrionRecoveryEngine {
    fun plan(kind: OrionFailureKind, retryCount: Int): OrionRecoveryPlan {
        require(retryCount in 0..100)
        return when (kind) {
            OrionFailureKind.NETWORK -> OrionRecoveryPlan(if (retryCount < 3) listOf(OrionRecoveryAction.RETRY_WITH_BACKOFF, OrionRecoveryAction.FALLBACK_OFFLINE) else listOf(OrionRecoveryAction.FALLBACK_OFFLINE), false)
            OrionFailureKind.MODEL_LOAD -> OrionRecoveryPlan(listOf(OrionRecoveryAction.UNLOAD_MODEL, OrionRecoveryAction.REDUCE_CONTEXT), false)
            OrionFailureKind.LOW_MEMORY -> OrionRecoveryPlan(listOf(OrionRecoveryAction.UNLOAD_MODEL, OrionRecoveryAction.REDUCE_CONTEXT), false)
            OrionFailureKind.STORAGE_FULL -> OrionRecoveryPlan(listOf(OrionRecoveryAction.FREE_SPACE_GUIDED, OrionRecoveryAction.REPORT_AND_STOP), true)
            OrionFailureKind.CORRUPT_INDEX -> OrionRecoveryPlan(listOf(OrionRecoveryAction.REBUILD_INDEX_FROM_SOURCE, OrionRecoveryAction.REPORT_AND_STOP), false)
            OrionFailureKind.PERMISSION_REVOKED -> OrionRecoveryPlan(listOf(OrionRecoveryAction.REQUEST_PERMISSION, OrionRecoveryAction.REPORT_AND_STOP), true)
            OrionFailureKind.UNKNOWN -> OrionRecoveryPlan(listOf(OrionRecoveryAction.REPORT_AND_STOP), true)
        }
    }
}

// POINT 33 — Evaluation Engine: transparent quality scoring; never treats a score as proof of truth.
data class OrionEvaluationEvidence(val provenancePresent: Boolean, val freshnessScore: Int, val relevanceScore: Int, val completenessScore: Int, val contradictionCount: Int)
data class OrionEvaluationResult(val score: Int, val label: String, val requiresReview: Boolean)
object OrionEvaluationEngine {
    fun evaluate(e: OrionEvaluationEvidence): OrionEvaluationResult {
        require(e.freshnessScore in 0..100 && e.relevanceScore in 0..100 && e.completenessScore in 0..100 && e.contradictionCount in 0..100)
        val raw = (e.freshnessScore * 0.20 + e.relevanceScore * 0.35 + e.completenessScore * 0.25 + if (e.provenancePresent) 20 else 0).toInt()
        val score = (raw - e.contradictionCount * 8).coerceIn(0, 100)
        val label = when { !e.provenancePresent -> "PROVENANCE_MISSING"; e.contradictionCount > 0 -> "CONTRADICTORY"; score >= 80 -> "STRONG"; score >= 55 -> "MODERATE"; else -> "WEAK" }
        return OrionEvaluationResult(score, label, !e.provenancePresent || e.contradictionCount > 0 || score < 55)
    }
}


/** Single integration surface for the CORE. Platform adapters supply real profiles, routes and approved plugin manifests. */
class OrionPlatformEngineHub(
    pluginManifests: List<OrionPluginManifest> = emptyList(),
    apiRoutes: List<OrionApiRoute> = emptyList(),
    maxNotifications: Int = 256,
    private val now: () -> Long = System::currentTimeMillis
) {
    val plugins = OrionPluginRegistry(pluginManifests)
    val notifications = OrionNotificationEngine(now, maxNotifications)
    val events = OrionEventEngine()
    private val apiGateway = OrionApiGateway(apiRoutes, now = now)

    fun authorizeApi(method: String, path: String, bodyBytes: Int, identity: OrionIdentity?, correlationId: String): OrionApiDecision =
        apiGateway.authorize(method, path, bodyBytes, identity, correlationId)

    fun planWorkflow(steps: List<OrionWorkflowStep>, allowedCapabilities: Set<String>): OrionWorkflowPlan =
        OrionWorkflowEngine.plan(steps, allowedCapabilities)

    fun assessUpdate(currentVersion: String, coreVersion: String, platform: String, manifest: OrionUpdateManifest): OrionUpdateDecision =
        OrionUpdateEngine.assess(currentVersion, coreVersion, platform, manifest)

    fun planBackup(snapshots: List<OrionBackupSnapshot>, maxCount: Int, maxBytes: Long): OrionBackupPlan =
        OrionBackupEngine.plan(snapshots, maxCount, maxBytes)

    fun resourceManager(profile: RuntimeCapabilityProfile): OrionResourceManager = OrionResourceManager(profile, now)

    fun recoveryPlan(kind: OrionFailureKind, retryCount: Int): OrionRecoveryPlan =
        OrionRecoveryEngine.plan(kind, retryCount)

    fun evaluate(evidence: OrionEvaluationEvidence): OrionEvaluationResult =
        OrionEvaluationEngine.evaluate(evidence)
}
