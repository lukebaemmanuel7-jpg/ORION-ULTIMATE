package com.orion.assistant.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveResourcePolicyTest {
    private fun profile(
        totalGb: Long = 4, availableMb: Long = 1400, lowMemory: Boolean = false,
        thermal: Int = 0, powerSave: Boolean = false
    ) = RuntimeCapabilityProfile(
        platform = "Android", deviceName = "Test device", osVersion = "Android test",
        cpuArchitecture = "arm64-v8a", logicalProcessors = 8,
        totalRamBytes = totalGb * 1024L * 1024L * 1024L,
        availableRamBytes = availableMb * 1024L * 1024L,
        lowMemory = lowMemory, totalStorageBytes = 16L * 1024L * 1024L * 1024L, freeStorageBytes = 8L * 1024L * 1024L * 1024L,
        gpuRenderer = null, npuStatus = "unknown", batteryPercent = 80, charging = false,
        thermalStatus = "NORMAL", thermalSeverity = thermal, powerSaveMode = powerSave,
        networkTransport = "WI-FI"
    )

    @Test fun lowMemorySelectsEco() {
        assertTrue(AdaptiveResourcePolicy.recommendMode(profile(lowMemory = true)) == OrionPerformanceMode.ECO)
    }

    @Test fun powerSaverSelectsEco() {
        assertTrue(AdaptiveResourcePolicy.recommendMode(profile(powerSave = true)) == OrionPerformanceMode.ECO)
    }

    @Test fun sufficientResourcesSelectPerformance() {
        assertTrue(AdaptiveResourcePolicy.recommendMode(profile(totalGb = 16, availableMb = 6144)) == OrionPerformanceMode.PERFORMANCE)
    }

    @Test fun rejectsModelWhenSafeBudgetIsInsufficient() {
        val result = AdaptiveResourcePolicy.assessModelLoad(profile(availableMb = 700),
            1_100L * 1024L * 1024L, 640)
        assertFalse(result.allowed)
    }

    @Test fun acceptsSmallModelWhenSafeBudgetIsSufficient() {
        val result = AdaptiveResourcePolicy.assessModelLoad(profile(availableMb = 1600),
            480L * 1024L * 1024L, 640)
        assertTrue(result.allowed)
    }

    @Test fun invalidContextIsRejected() {
        val result = AdaptiveResourcePolicy.assessModelLoad(profile(), 300L * 1024L * 1024L, 9000)
        assertFalse(result.allowed)
    }

    @Test fun unknownRamIsRejected() {
        val unknown = profile().copy(totalRamBytes = 0L, availableRamBytes = 0L)
        val result = AdaptiveResourcePolicy.assessModelLoad(unknown, 300L * 1024L * 1024L, 512)
        assertFalse(result.allowed)
    }

    @Test fun criticalThermalStateRejectsModel() {
        val result = AdaptiveResourcePolicy.assessModelLoad(profile(totalGb = 8, availableMb = 4096, thermal = 4),
            200L * 1024L * 1024L, 512)
        assertFalse(result.allowed)
    }
}
