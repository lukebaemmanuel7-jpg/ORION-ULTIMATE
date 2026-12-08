package com.orion.assistant.core

enum class OrionPeerLifecycle { DISCOVERED, PAIRED, OFFLINE, REVOKED }

data class OrionPeerObservation(
    val device: OrionFederatedDevice,
    val observedAtEpochSeconds: Long,
    val rttMillis: Long? = null
)

data class OrionPeerSnapshot(
    val device: OrionFederatedDevice,
    val lifecycle: OrionPeerLifecycle,
    val lastSeenEpochSeconds: Long,
    val rttMillis: Long?
)

enum class OrionMultiDeviceStatus { READY, APPROVAL_REQUIRED, DENIED, UNAVAILABLE }

data class OrionSyncItemMetadata(
    val domain: OrionSyncDomain,
    val recordId: String,
    val contentHash: String,
    val estimatedBytes: Long,
    val version: OrionSyncRecordVersion
)

data class OrionSyncBatch(
    val index: Int,
    val items: List<OrionSyncItemMetadata>,
    val estimatedBytes: Long
)

data class OrionMultiDeviceSyncPlan(
    val status: OrionMultiDeviceStatus,
    val peerDeviceId: String,
    val batches: List<OrionSyncBatch>,
    val reason: String
)

/**
 * Orchestrates existing pairing, trust, consent, causal-conflict and node-planning
 * contracts. It is intentionally a planner/registry, not a network transport.
 * Discovery never pins a key and no method sends data or executes remote code.
 */
class OrionMultiDeviceEngine(
    private val localDeviceId: String,
    private val trustStore: OrionPeerTrustStore,
    private val peerTtlSeconds: Long = DEFAULT_PEER_TTL_SECONDS
) {
    private val peers = linkedMapOf<String, OrionPeerSnapshot>()

    init {
        require(localDeviceId.matches(DEVICE_ID_PATTERN))
        require(peerTtlSeconds in 30L..86_400L)
    }

    @Synchronized
    fun observe(observation: OrionPeerObservation): OrionPeerSnapshot? {
        val device = observation.device
        if (!device.isValid() || device.deviceId == localDeviceId ||
            observation.observedAtEpochSeconds <= 0 ||
            observation.rttMillis?.let { it !in 0L..60_000L } == true) return null

        val trusted = runCatching {
            trustStore.isTrusted(device.deviceId, device.signingKeyId)
        }.getOrDefault(false)

        val previous = peers[device.deviceId]
        if (previous?.lifecycle == OrionPeerLifecycle.REVOKED) return previous
        if (previous != null && observation.observedAtEpochSeconds < previous.lastSeenEpochSeconds) return previous
        // A changed key never inherits the old peer's trust.
        val lifecycle = when {
            previous != null && previous.device.signingKeyId != device.signingKeyId ->
                OrionPeerLifecycle.DISCOVERED
            trusted -> OrionPeerLifecycle.PAIRED
            else -> OrionPeerLifecycle.DISCOVERED
        }
        return OrionPeerSnapshot(device, lifecycle, observation.observedAtEpochSeconds,
            observation.rttMillis).also { peers[device.deviceId] = it }
    }

    /** Called only after the pairing protocol has completed and the user approved the peer. */
    @Synchronized
    fun confirmPaired(device: OrionFederatedDevice, explicitlyApproved: Boolean,
                      nowEpochSeconds: Long): Boolean {
        if (!explicitlyApproved || !device.isValid() || device.deviceId == localDeviceId ||
            nowEpochSeconds <= 0L) return false
        val trusted = runCatching {
            trustStore.isTrusted(device.deviceId, device.signingKeyId)
        }.getOrDefault(false)
        if (!trusted) return false
        peers[device.deviceId] = OrionPeerSnapshot(
            device, OrionPeerLifecycle.PAIRED, nowEpochSeconds, null
        )
        return true
    }

    @Synchronized
    fun markOffline(deviceId: String, nowEpochSeconds: Long): Boolean {
        val current = peers[deviceId] ?: return false
        if (current.lifecycle == OrionPeerLifecycle.REVOKED || nowEpochSeconds < current.lastSeenEpochSeconds) return false
        peers[deviceId] = current.copy(lifecycle = OrionPeerLifecycle.OFFLINE)
        return true
    }

    @Synchronized
    fun peer(deviceId: String, nowEpochSeconds: Long): OrionPeerSnapshot? {
        val current = peers[deviceId] ?: return null
        if (current.lifecycle == OrionPeerLifecycle.REVOKED) return current
        if (nowEpochSeconds < current.lastSeenEpochSeconds ||
            nowEpochSeconds - current.lastSeenEpochSeconds > peerTtlSeconds) {
            val offline = current.copy(lifecycle = OrionPeerLifecycle.OFFLINE)
            peers[deviceId] = offline
            return offline
        }
        val trusted = runCatching {
            trustStore.isTrusted(deviceId, current.device.signingKeyId)
        }.getOrDefault(false)
        val refreshed = current.copy(
            lifecycle = if (trusted) OrionPeerLifecycle.PAIRED else OrionPeerLifecycle.DISCOVERED
        )
        peers[deviceId] = refreshed
        return refreshed
    }

    @Synchronized
    fun revoke(deviceId: String, explicitlyApproved: Boolean): Boolean {
        if (!explicitlyApproved) return false
        val current = peers[deviceId] ?: return false
        val revoked = runCatching { trustStore.revoke(deviceId, true) }.getOrDefault(false)
        if (revoked) peers[deviceId] = current.copy(lifecycle = OrionPeerLifecycle.REVOKED)
        return revoked
    }

    @Synchronized
    fun planDelegation(
        localProfile: RuntimeCapabilityProfile,
        model: ModelRuntimeCandidate,
        remoteProfiles: Map<String, RuntimeCapabilityProfile>,
        nowEpochSeconds: Long
    ): OrionExecutionPlan {
        val candidates = remoteProfiles.entries.mapNotNull { (deviceId, profile) ->
            val current = peer(deviceId, nowEpochSeconds) ?: return@mapNotNull null
            if (current.lifecycle != OrionPeerLifecycle.PAIRED) return@mapNotNull null
            OrionNodeCandidate(deviceId, profile, reachable = true, paired = true)
        }
        // NodeFederationPlanner returns REMOTE_PENDING_APPROVAL; it never executes remotely.
        return NodeFederationPlanner.plan(localProfile, model, candidates)
    }

    @Synchronized
    fun planSync(
        request: OrionSyncRequest,
        consent: OrionSyncConsent,
        items: List<OrionSyncItemMetadata>,
        localVersions: Map<String, OrionSyncRecordVersion>,
        nowEpochSeconds: Long,
        maxBatchItems: Int = DEFAULT_BATCH_ITEMS,
        maxBatchBytes: Long = DEFAULT_BATCH_BYTES
    ): OrionMultiDeviceSyncPlan {
        val peer = peer(request.peerDeviceId, nowEpochSeconds)
            ?: return denied(request.peerDeviceId, "Appareil inconnu.")
        if (peer.lifecycle != OrionPeerLifecycle.PAIRED ||
            !OrionSyncPolicy.validate(request, localDeviceId, consent, trustStore, nowEpochSeconds)) {
            return denied(request.peerDeviceId, "Appareil non approuvé ou consentement invalide.")
        }
        if (items.size > MAX_PLAN_ITEMS || maxBatchItems !in 1..DEFAULT_BATCH_ITEMS ||
            maxBatchBytes !in 1L..DEFAULT_BATCH_BYTES) {
            return denied(request.peerDeviceId, "Limites du lot dépassées.")
        }

        val eligible = ArrayList<OrionSyncItemMetadata>()
        for (item in items) {
            if (item.domain !in request.domains ||
                item.domain !in consent.approvedDomains ||
                item.recordId.isBlank() || item.recordId.length > 128 ||
                !HASH_PATTERN.matches(item.contentHash) ||
                item.estimatedBytes !in 1L..MAX_ITEM_BYTES ||
                (item.version.tombstone && (!request.includeDeletes || !consent.allowDeletes)) ||
                item.version.recordId != item.recordId ||
                item.version.contentHash != item.contentHash ||
                !item.version.clock.isValid()) {
                return denied(request.peerDeviceId, "Métadonnées de synchronisation invalides.")
            }
            val local = localVersions[item.recordId]
            if (local != null) {
                when (OrionSyncConflictResolver.decide(local, item.version)) {
                    OrionConflictDecision.KEEP_LOCAL,
                    OrionConflictDecision.IDENTICAL -> continue
                    OrionConflictDecision.MERGE_REQUIRED ->
                        return OrionMultiDeviceSyncPlan(OrionMultiDeviceStatus.APPROVAL_REQUIRED,
                            request.peerDeviceId, emptyList(),
                            "Conflit causal : arbitrage explicite requis pour ${item.recordId}.")
                    OrionConflictDecision.ACCEPT_REMOTE -> Unit
                }
            }
            eligible += item
        }

        val batches = mutableListOf<OrionSyncBatch>()
        var current = mutableListOf<OrionSyncItemMetadata>()
        var bytes = 0L
        var totalBytes = 0L
        for (item in eligible.sortedWith(compareBy<OrionSyncItemMetadata> { it.domain.name }.thenBy { it.recordId })) {
            if (totalBytes > MAX_PLAN_BYTES - item.estimatedBytes) {
                return denied(request.peerDeviceId, "Quota total du plan dépassé.")
            }
            if (current.isNotEmpty() &&
                (current.size >= maxBatchItems || bytes > maxBatchBytes - item.estimatedBytes)) {
                batches += OrionSyncBatch(batches.size, current.toList(), bytes)
                current = mutableListOf()
                bytes = 0L
            }
            current += item
            bytes += item.estimatedBytes
            totalBytes += item.estimatedBytes
        }
        if (current.isNotEmpty()) batches += OrionSyncBatch(batches.size, current.toList(), bytes)
        return OrionMultiDeviceSyncPlan(OrionMultiDeviceStatus.READY, request.peerDeviceId,
            batches, "Plan validé; aucun transfert n'a encore été effectué.")
    }

    @Synchronized
    fun snapshots(nowEpochSeconds: Long): List<OrionPeerSnapshot> =
        peers.keys.toList().mapNotNull { peer(it, nowEpochSeconds) }
            .sortedBy { it.device.deviceId }

    private fun denied(peerId: String, reason: String) =
        OrionMultiDeviceSyncPlan(OrionMultiDeviceStatus.DENIED, peerId, emptyList(), reason)

    companion object {
        const val DEFAULT_PEER_TTL_SECONDS = 180L
        const val DEFAULT_BATCH_ITEMS = 64
        const val DEFAULT_BATCH_BYTES = 4L * 1024 * 1024
        const val MAX_ITEM_BYTES = 1024L * 1024
        const val MAX_PLAN_BYTES = 16L * 1024 * 1024
        const val MAX_PLAN_ITEMS = 4096
        private val DEVICE_ID_PATTERN = Regex("[A-Za-z0-9._-]{8,80}")
        private val HASH_PATTERN = Regex("[a-f0-9]{64}")
    }
}
