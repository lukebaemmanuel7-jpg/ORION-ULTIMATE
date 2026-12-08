package com.orion.assistant.core

/**
 * Contrat commun de capacités. Les adaptateurs Android, Windows et Linux
 * doivent renseigner ce modèle sans inventer les valeurs qu'ils ne peuvent lire.
 */
data class RuntimeCapabilityProfile(
    val platform: String,
    val deviceName: String,
    val osVersion: String,
    val cpuArchitecture: String,
    val logicalProcessors: Int,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val lowMemory: Boolean,
    val totalStorageBytes: Long,
    val freeStorageBytes: Long,
    val gpuRenderer: String?,
    val gpuMemoryBytes: Long? = null,
    val npuStatus: String,
    val batteryPercent: Int?,
    val charging: Boolean?,
    val thermalStatus: String,
    /** Valeur Android : -1 si inconnue, 0 à 6 selon la gravité. */
    val thermalSeverity: Int,
    val powerSaveMode: Boolean?,
    val networkTransport: String,
    val capturedAtEpochMs: Long = System.currentTimeMillis(),
    val cpuModel: String? = null
) {
    val hasKnownRam: Boolean get() = totalRamBytes > 0L && availableRamBytes > 0L
    val hasKnownStorage: Boolean get() = totalStorageBytes > 0L && freeStorageBytes >= 0L
}
