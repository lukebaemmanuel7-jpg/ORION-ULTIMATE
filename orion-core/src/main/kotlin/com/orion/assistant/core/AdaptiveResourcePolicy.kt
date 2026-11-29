package com.orion.assistant.core

import kotlin.math.max

enum class OrionPerformanceMode(val label: String) {
    ECO("ÉCO"), BALANCED("ÉQUILIBRÉ"), PERFORMANCE("PERFORMANCE"), MAXIMUM("MAXIMUM")
}

data class ModelLoadAssessment(
    val allowed: Boolean,
    val estimatedRequiredBytes: Long,
    val safeBudgetBytes: Long,
    val reason: String
)

/** Politique déterministe. Les seuils sont des garde-fous initiaux à calibrer sur appareils réels. */
object AdaptiveResourcePolicy {
    private const val MIB = 1024L * 1024L
    private const val GIB = 1024L * MIB

    fun recommendMode(profile: RuntimeCapabilityProfile): OrionPerformanceMode {
        if (profile.lowMemory || !profile.hasKnownRam || profile.availableRamBytes < 768L * MIB ||
            profile.thermalSeverity >= 3 || profile.powerSaveMode == true ||
            (profile.batteryPercent != null && profile.batteryPercent < 18 && profile.charging != true)
        ) return OrionPerformanceMode.ECO

        if (profile.totalRamBytes >= 8L * GIB && profile.availableRamBytes >= 2L * GIB &&
            profile.logicalProcessors >= 6 && profile.thermalSeverity in -1..2
        ) return OrionPerformanceMode.PERFORMANCE

        // MAXIMUM reste une sélection manuelle et n'est jamais choisi automatiquement.
        return OrionPerformanceMode.BALANCED
    }

    /** La taille GGUF ne représente pas la RAM du runtime : marge, contexte et réserve OS inclus. */
    fun assessModelLoad(profile: RuntimeCapabilityProfile, modelBytes: Long, contextTokens: Int): ModelLoadAssessment {
        if (modelBytes < 8L) return denied("Fichier GGUF absent ou incomplet.")
        if (contextTokens !in 256..8192) return denied("Contexte hors limites de sécurité (256 à 8192 tokens).")
        if (!profile.hasKnownRam) return denied("RAM disponible inconnue : chargement refusé par prudence.")
        if (profile.lowMemory) return denied("Pression mémoire élevée : chargement suspendu.")
        if (profile.thermalSeverity >= 3) return denied("Température système sévère ou critique : attends le refroidissement.")

        val reserve = max(384L * MIB, profile.totalRamBytes / 100L * 12L)
        val available = profile.availableRamBytes.coerceAtMost(profile.totalRamBytes)
        val budget = (available - reserve).coerceAtLeast(0L)
        val contextBlocks = ((contextTokens + 127) / 128).toLong()
        val contextOverhead = contextBlocks * 4L * MIB
        val estimated = safeAdd(safeAdd(modelBytes, modelBytes / 5L), safeAdd(96L * MIB, contextOverhead))
        val allowed = estimated <= budget
        val reason = if (allowed) {
            "Budget acceptable : estimation " + formatBytes(estimated) + ", budget ORION " + formatBytes(budget) + "."
        } else {
            "Chargement refusé : estimation " + formatBytes(estimated) + ", budget ORION " + formatBytes(budget) + " après réserve système."
        }
        return ModelLoadAssessment(allowed, estimated, budget, reason)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "inconnu"
        val mb = bytes / MIB
        return if (mb >= 1024L) String.format(java.util.Locale.ROOT, "%.1f Go", mb / 1024.0) else "$mb Mo"
    }

    private fun denied(reason: String) = ModelLoadAssessment(false, 0L, 0L, reason)
    private fun safeAdd(a: Long, b: Long): Long = if (b > 0L && a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b
}
