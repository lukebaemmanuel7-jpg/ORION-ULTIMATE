package com.orion.assistant.core

import kotlin.math.max

enum class OrionPerformanceMode(val label: String) {
    ECO("ÉCO"), BALANCED("ÉQUILIBRÉ"), PERFORMANCE("PERFORMANCE"), MAXIMUM("MAXIMUM")
}

data class RuntimeCapabilityProfile(
    val platform: String, val deviceName: String, val osVersion: String,
    val cpuArchitecture: String, val logicalProcessors: Int,
    val totalRamBytes: Long, val availableRamBytes: Long, val lowMemory: Boolean,
    val freeStorageBytes: Long, val gpuRenderer: String?, val npuStatus: String,
    val batteryPercent: Int?, val charging: Boolean?, val thermalStatus: String,
    val thermalSeverity: Int, val powerSaveMode: Boolean, val networkTransport: String
)

data class ModelLoadAssessment(
    val allowed: Boolean, val estimatedRequiredBytes: Long, val safeBudgetBytes: Long, val reason: String
)

/** Politique déterministe indépendante de l'interface. Seuils initiaux à valider sur appareils réels. */
object AdaptiveResourcePolicy {
    private const val MIB = 1024L * 1024L
    private const val GIB = 1024L * MIB

    fun recommendMode(profile: RuntimeCapabilityProfile): OrionPerformanceMode {
        if (profile.lowMemory || profile.availableRamBytes < 768L * MIB ||
            profile.thermalSeverity >= 4 || profile.powerSaveMode ||
            (profile.batteryPercent != null && profile.batteryPercent < 18 && profile.charging != true)
        ) return OrionPerformanceMode.ECO

        if (profile.totalRamBytes >= 8L * GIB && profile.availableRamBytes >= 2L * GIB &&
            profile.logicalProcessors >= 6 && profile.thermalSeverity <= 2
        ) return OrionPerformanceMode.PERFORMANCE

        return OrionPerformanceMode.BALANCED
    }

    /**
     * La taille GGUF seule ne représente pas la RAM réelle. On ajoute une marge
     * runtime/contexte et on réserve de la mémoire à l'OS et aux autres applications.
     */
    fun assessModelLoad(profile: RuntimeCapabilityProfile, modelBytes: Long, contextTokens: Int): ModelLoadAssessment {
        if (modelBytes < 8L) return ModelLoadAssessment(false, 0L, 0L, "Fichier GGUF absent ou incomplet.")
        if (profile.lowMemory) return ModelLoadAssessment(false, 0L, 0L, "Pression mémoire élevée : chargement suspendu.")
        if (profile.thermalSeverity >= 5) return ModelLoadAssessment(false, 0L, 0L, "Température système trop élevée : attends le refroidissement.")

        val reserve = max(384L * MIB, profile.totalRamBytes * 12L / 100L)
        val budget = (profile.availableRamBytes - reserve).coerceAtLeast(0L)
        val contextBlocks = ((contextTokens.coerceIn(128, 4096) + 127) / 128).toLong()
        val contextOverhead = contextBlocks * 4L * MIB
        val estimated = modelBytes + modelBytes / 5L + 96L * MIB + contextOverhead
        val allowed = estimated <= budget
        val estimateMb = estimated / MIB
        val budgetMb = budget / MIB
        val reason = if (allowed) {
            "Budget acceptable : estimation " + estimateMb + " Mo, budget ORION " + budgetMb + " Mo."
        } else {
            "Chargement refusé : estimation " + estimateMb + " Mo, budget ORION " + budgetMb + " Mo après réserve système."
        }
        return ModelLoadAssessment(allowed, estimated, budget, reason)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "inconnu"
        val mb = bytes / MIB
        return if (mb >= 1024L) String.format(java.util.Locale.ROOT, "%.1f Go", mb / 1024.0) else "$mb Mo"
    }
}
