package com.orion.assistant.core

/** Contrat de capacités indépendant d'une API système. Les adaptateurs Android, Windows et Linux produisent ce profil. */
data class RuntimeCapabilityProfile(
    val platform: String,
    val osVersion: String,
    val deviceName: String,
    val cpuArchitecture: String,
    val logicalProcessors: Int,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val totalStorageBytes: Long,
    val freeStorageBytes: Long,
    val gpuRenderer: String? = null,
    val gpuMemoryBytes: Long? = null,
    val npuStatus: String = "non exposé",
    val thermalStatus: String = "inconnu",
    val thermalSeverity: Int? = null,
    val powerSaveMode: Boolean = false,
    val batteryPercent: Int? = null,
    val networkTransport: String = "inconnu",
    val capturedAtEpochMs: Long = System.currentTimeMillis()
) {
    val hasKnownRam: Boolean get() = totalRamBytes > 0 && availableRamBytes > 0
    val hasKnownStorage: Boolean get() = totalStorageBytes > 0 && freeStorageBytes >= 0
}
