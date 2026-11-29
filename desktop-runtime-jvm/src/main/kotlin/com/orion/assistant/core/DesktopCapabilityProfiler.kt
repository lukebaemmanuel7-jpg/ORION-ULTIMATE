package com.orion.assistant.core

import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory
import java.net.NetworkInterface
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Profilage JVM en lecture seule pour Windows/Linux.
 * Les informations non exposées de façon portable (GPU/VRAM, NPU, batterie, température)
 * restent explicitement inconnues au lieu d'être déduites du nom du PC.
 */
object DesktopCapabilityProfiler : CapabilityProfileProvider {
    override fun collect(): RuntimeCapabilityProfile = collect(Paths.get(System.getProperty("user.home", ".")))

    fun collect(dataPath: Path): RuntimeCapabilityProfile {
        val osName = System.getProperty("os.name", "unknown")
        val platform = when {
            osName.contains("win", ignoreCase = true) -> "WINDOWS"
            osName.contains("linux", ignoreCase = true) -> "LINUX"
            else -> "OTHER"
        }
        val bean = ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean
        val totalRam = runCatching { bean?.totalMemorySize ?: 0L }.getOrDefault(0L).coerceAtLeast(0L)
        val freeRam = runCatching { bean?.freeMemorySize ?: 0L }.getOrDefault(0L).coerceAtLeast(0L)
        val lowMemory = totalRam <= 0L || freeRam < maxOf(512L * 1024L * 1024L, totalRam / 10L)

        val store = runCatching { Files.getFileStore(dataPath.toAbsolutePath()) }.getOrNull()
        val totalStorage = runCatching { store?.totalSpace ?: 0L }.getOrDefault(0L)
        val freeStorage = runCatching { store?.usableSpace ?: 0L }.getOrDefault(0L)
        val network = detectNetworkTransport()

        return RuntimeCapabilityProfile(
            platform = platform,
            deviceName = when (platform) {
                "WINDOWS" -> "PC Windows"
                "LINUX" -> "PC Linux"
                else -> "PC"
            },
            osVersion = osName + " " + System.getProperty("os.version", ""),
            cpuArchitecture = System.getProperty("os.arch", "unknown"),
            logicalProcessors = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            totalRamBytes = totalRam,
            availableRamBytes = freeRam,
            lowMemory = lowMemory,
            totalStorageBytes = totalStorage,
            freeStorageBytes = freeStorage,
            gpuRenderer = null,
            gpuMemoryBytes = null,
            npuStatus = "non exposé par la JVM standard",
            batteryPercent = null,
            charging = null,
            thermalStatus = "non exposé par la JVM standard",
            thermalSeverity = -1,
            powerSaveMode = false,
            networkTransport = network
        )
    }

    private fun detectNetworkTransport(): String = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val active = interfaces.firstOrNull { it.isUp && !it.isLoopback } ?: return@runCatching "HORS LIGNE"
        val name = active.name.lowercase()
        when {
            name.contains("wlan") || name.contains("wifi") || name.startsWith("wl") -> "WI-FI"
            name.startsWith("eth") || name.startsWith("en") -> "ETHERNET"
            else -> "CONNECTÉ"
        }
    }.getOrDefault("INDISPONIBLE")
}
