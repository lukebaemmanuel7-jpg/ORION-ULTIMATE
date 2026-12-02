package com.orion.assistant.core

/**
 * Resource snapshot consumed by ORION's runtime/model policy.
 * Values are observations, not guarantees; probes must refresh them before
 * loading a model and may return null when a metric is unavailable.
 */
data class OrionRuntimeProfile(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val availableStorageBytes: Long,
    val cpuCores: Int,
    val supportedAbis: Set<String> = emptySet(),
    val batteryPercent: Int? = null,
    val thermalStatus: Int? = null,
    val networkAvailable: Boolean = false
) {
    init {
        require(totalRamBytes >= 0L)
        require(availableRamBytes >= 0L)
        require(availableStorageBytes >= 0L)
        require(cpuCores >= 0)
        require(batteryPercent == null || batteryPercent in 0..100)
    }
}

/** Declared model constraints. A zero minimum means that metric is irrelevant. */
data class OrionModelRequirements(
    val minimumAvailableRamBytes: Long = 0L,
    val minimumAvailableStorageBytes: Long = 0L,
    val minimumCpuCores: Int = 0,
    val requiredAbi: String? = null,
    val requiresNetwork: Boolean = false,
    val localOnly: Boolean = false,
    val preferred: Boolean = false
) {
    init {
        require(minimumAvailableRamBytes >= 0L)
        require(minimumAvailableStorageBytes >= 0L)
        require(minimumCpuCores >= 0)
        require(requiredAbi == null || requiredAbi.isNotBlank())
    }
}

data class OrionModelCandidateFit(
    val candidateId: String,
    val eligible: Boolean,
    val score: Int,
    val reasons: List<String>
)

/**
 * Deterministic resource-aware candidate ordering.
 * Unknown runtime profile deliberately preserves the caller's configured
 * order; ORION never invents hardware measurements.
 */
object OrionModelSelectionPolicy {
    fun rank(
        candidates: List<OrionModelCandidate>,
        profile: OrionRuntimeProfile?
    ): List<OrionModelCandidate> {
        if (profile == null) return candidates.toList()
        return candidates.mapIndexed { index, candidate ->
            val fit = evaluate(candidate, profile)
            Triple(candidate, fit, index)
        }.filter { it.second.eligible }
            .sortedWith(
                compareByDescending<Triple<OrionModelCandidate, OrionModelCandidateFit, Int>> { it.second.score }
                    .thenBy { it.third }
            )
            .map { it.first }
    }

    fun evaluate(
        candidate: OrionModelCandidate,
        profile: OrionRuntimeProfile
    ): OrionModelCandidateFit {
        val r = candidate.requirements
        val reasons = mutableListOf<String>()
        if (profile.availableRamBytes < r.minimumAvailableRamBytes) reasons += "insufficient_available_ram"
        if (profile.availableStorageBytes < r.minimumAvailableStorageBytes) reasons += "insufficient_available_storage"
        if (profile.cpuCores < r.minimumCpuCores) reasons += "insufficient_cpu_cores"
        if (r.requiredAbi != null && r.requiredAbi !in profile.supportedAbis) reasons += "unsupported_abi"
        if (r.requiresNetwork && !profile.networkAvailable) reasons += "network_required"
        val score = (if (r.localOnly) 100 else 0) +
            (if (r.preferred) 20 else 0) +
            (profile.availableRamBytes / (256L * 1024L * 1024L)).coerceAtMost(20L).toInt() +
            (profile.cpuCores.coerceAtMost(16))
        return OrionModelCandidateFit(candidate.id, reasons.isEmpty(), score, reasons)
    }
}
