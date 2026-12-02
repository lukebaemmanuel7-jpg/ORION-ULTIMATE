package com.orion.assistant.core

/**
 * Ordered, local-first model failover for the single ORION CORE.
 *
 * Candidates are tried in priority order. A null result, blank answer or
 * exception marks that candidate as unavailable for a bounded cooldown after
 * repeated failures. A successful response resets its failure counter.
 *
 * The router does not create threads, download models, or bypass provider
 * permissions. Callers must invoke it off the Android main thread.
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

    @Synchronized
    override fun generate(request: OrionModelRequest): OrionModelResult? {
        val now = clockMillis()
        val orderedCandidates = OrionModelSelectionPolicy.rank(candidates, runtimeProfileProvider())
        for (candidate in orderedCandidates) {
            val state = health.getValue(candidate.id)
            if (state.unavailableUntilMillis > now) continue

            val result = runCatching { candidate.gateway.generate(request) }.getOrNull()
            if (result == null || result.answer.isBlank()) {
                state.consecutiveFailures++
                if (state.consecutiveFailures >= failuresBeforeCooldown) {
                    state.unavailableUntilMillis = now + cooldownMillis
                    state.consecutiveFailures = 0
                }
                continue
            }

            state.consecutiveFailures = 0
            state.unavailableUntilMillis = 0L
            return result.copy(
                provider = result.provider.ifBlank { candidate.id }
            )
        }
        return null
    }

    /** Snapshot for diagnostics; does not expose mutable internal state. */
    @Synchronized
    fun healthSnapshot(): Map<String, OrionModelCandidateHealth> {
        val now = clockMillis()
        return health.mapValues { (id, state) ->
            OrionModelCandidateHealth(
                consecutiveFailures = state.consecutiveFailures,
                coolingDown = state.unavailableUntilMillis > now,
                retryAtMillis = state.unavailableUntilMillis.takeIf { it > now }
            )
        }
    }
}

data class OrionModelCandidateHealth(
    val consecutiveFailures: Int,
    val coolingDown: Boolean,
    val retryAtMillis: Long?
)
