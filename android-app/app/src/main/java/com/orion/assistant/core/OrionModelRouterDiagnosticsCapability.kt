package com.orion.assistant.core

/**
 * Exposes router health counters through the CORE capability gate.
 * These counters describe observed failures/cooldowns only; they do not claim
 * that a provider is reachable or that a model is ready.
 */
object OrionModelRouterDiagnosticsCapability {
    const val ID = "models.router.health"

    fun register(
        registry: OrionCapabilityRegistry,
        snapshotProvider: () -> Map<String, OrionModelCandidateHealth>
    ): Boolean = registry.register(
        descriptor = OrionCapabilityDescriptor(
            id = ID,
            title = "Consulter les diagnostics du routage des modèles"
        )
    ) {
        val snapshot = snapshotProvider()
        mapOf(
            "candidate_count" to snapshot.size.toString(),
            "candidate_ids" to snapshot.keys.sorted().joinToString(","),
            "cooldown_count" to snapshot.values.count { it.coolingDown }.toString(),
            "consecutive_failures_total" to snapshot.values.sumOf { it.consecutiveFailures }.toString(),
            "readiness_claimed" to "false"
        )
    }
}
