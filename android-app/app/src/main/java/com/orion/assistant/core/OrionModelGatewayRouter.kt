package com.orion.assistant.core

/**
 * Ordered, local-first model failover for the single ORION CORE.
 *
 * Candidates are tried in priority order. A null result, blank answer or
 * exception marks that candidate as unavailable for a bounded cooldown after
 * repeated failures. A successful response resets its failure counter.
 *
 * The router does not create threads, download models, or bypass provider
 * permissions. Model generation is serialized to enforce ORION's one-heavy-task
 * policy. Callers must invoke it off the Android main thread.
 */
data class OrionModelCandidate(
    val id: String,
    val gateway: OrionModelGateway,
    val requirements: OrionModelRequirements = OrionModelRequirements()
)

class OrionModelGatewayRouter(
    candidates: List<OrionModelCandidate>,
    private val failuresBeforeCooldown: Int = 2,
    private val cooldownMillis: Long = 30_000L,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val runtimeProfileProvider: () -> OrionRuntimeProfile? = { null }
) : OrionModelGateway {

    private data class Health(
        val lock: Any = Any(),
        var consecutiveFailures: Int = 0,
        var unavailableUntilMillis: Long = 0L
    )

    private val candidates = candidates.toList()
    private val health = candidates.associate { it.id to Health() }

    init {
        require(candidates.isNotEmpty()) { "At least one model candidate is required." }
        require(candidates.all { it.id.isNotBlank() }) { "Candidate identifiers must not be blank." }
        require(candidates.map { it.id }.distinct().size == candidates.size) {
            "Candidate identifiers must be unique."
        }
        require(failuresBeforeCooldown > 0)
        require(cooldownMillis >= 0L)
    }

    /**
     * The whole selection/failover transaction is serialized. This protects
     * low-memory devices from overlapping model inference and keeps health
     * accounting deterministic.
     */
    @Synchronized
    override fun generate(request: OrionModelRequest): OrionModelResult? {
        val profile = runCatching { runtimeProfileProvider() }.getOrNull()
        val orderedCandidates = OrionModelSelectionPolicy.rank(candidates, profile)
        for (candidate in orderedCandidates) {
            val state = health.getValue(candidate.id)
            val now = clockMillis()
            val coolingDown = synchronized(state.lock) {
                state.unavailableUntilMillis > now
            }
            if (coolingDown) continue

            val result = runCatching { candidate.gateway.generate(request) }.getOrNull()
            synchronized(state.lock) {
                if (result == null || result.answer.isBlank()) {
                    state.consecutiveFailures++
                    if (state.consecutiveFailures >= failuresBeforeCooldown) {
                        state.unavailableUntilMillis = safeAdd(clockMillis(), cooldownMillis)
                        state.consecutiveFailures = 0
                    }
                } else {
                    state.consecutiveFailures = 0
                    state.unavailableUntilMillis = 0L
                }
            }
            if (result == null || result.answer.isBlank()) continue

            return result.copy(
                provider = result.provider.ifBlank { candidate.id }
            )
        }
        return null
    }

    /** Snapshot for diagnostics; does not expose mutable internal state. */
    fun healthSnapshot(): Map<String, OrionModelCandidateHealth> {
        val now = clockMillis()
        return health.mapValues { (_, state) ->
            synchronized(state.lock) {
                OrionModelCandidateHealth(
                    consecutiveFailures = state.consecutiveFailures,
                    coolingDown = state.unavailableUntilMillis > now,
                    retryAtMillis = state.unavailableUntilMillis.takeIf { it > now }
                )
            }
        }
    }

    private fun safeAdd(value: Long, delta: Long): Long =
        if (delta > 0L && value > Long.MAX_VALUE - delta) Long.MAX_VALUE else value + delta
}

data class OrionModelCandidateHealth(
    val consecutiveFailures: Int,
    val coolingDown: Boolean,
    val retryAtMillis: Long?
)
