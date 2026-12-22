package com.orion.assistant.core

/**
 * Exposes the real host runtime probe through the CORE capability gate.
 * The provider is injected so the CORE remains platform-independent and tests
 * can verify the exact contract without fabricating device measurements.
 */
object OrionRuntimeProfileCapability {
    const val ID = "runtime.profile"

    fun register(
        registry: OrionCapabilityRegistry,
        snapshotProvider: () -> OrionRuntimeProfile?
    ): Boolean = registry.register(
        descriptor = OrionCapabilityDescriptor(
            id = ID,
            title = "Consulter le profil réel des ressources de l'appareil"
        )
    ) {
        val profile = snapshotProvider()
        if (profile == null) {
            mapOf(
                "available" to "false",
                "reason" to "runtime_profile_unavailable"
            )
        } else {
            mapOf(
                "available" to "true",
                "total_ram_bytes" to profile.totalRamBytes.toString(),
                "available_ram_bytes" to profile.availableRamBytes.toString(),
                "available_storage_bytes" to profile.availableStorageBytes.toString(),
                "cpu_cores" to profile.cpuCores.toString(),
                "supported_abis" to profile.supportedAbis.sorted().joinToString(","),
                "battery_percent" to (profile.batteryPercent?.toString() ?: "unknown"),
                "thermal_status" to (profile.thermalStatus?.toString() ?: "unknown"),
                "network_available" to profile.networkAvailable.toString()
            )
        }
    }
}
