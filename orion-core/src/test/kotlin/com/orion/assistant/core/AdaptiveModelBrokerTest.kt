package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveModelBrokerTest {
    private fun profile(platform: String = "ANDROID", totalGb: Long = 8, availableGb: Long = 4) =
        RuntimeCapabilityProfile(
            platform = platform,
            deviceName = "test",
            osVersion = "test",
            cpuArchitecture = "arm64-v8a",
            logicalProcessors = 8,
            totalRamBytes = totalGb * 1024L * 1024L * 1024L,
            availableRamBytes = availableGb * 1024L * 1024L * 1024L,
            lowMemory = false,
            totalStorageBytes = 64L * 1024L * 1024L * 1024L,
            freeStorageBytes = 30L * 1024L * 1024L * 1024L,
            gpuRenderer = null,
            npuStatus = "unknown",
            batteryPercent = 80,
            charging = true,
            thermalStatus = "NORMAL",
            thermalSeverity = 0,
            powerSaveMode = false,
            networkTransport = "WI-FI"
        )

    @Test fun selectsHighestQualityCompatibleCandidateThatFits() {
        val low = ModelRuntimeCandidate("small", 200L * 1024L * 1024L, 512, qualityRank = 1)
        val high = ModelRuntimeCandidate("better", 400L * 1024L * 1024L, 768, qualityRank = 5)
        val result = AdaptiveModelBroker.choose(profile(), listOf(low, high))
        assertEquals("better", result.selected?.id)
        assertNotNull(result.assessment)
    }

    @Test fun rejectsCandidateForAnotherPlatform() {
        val windowsOnly = ModelRuntimeCandidate(
            "windows-model", 200L * 1024L * 1024L, 512,
            supportedPlatforms = setOf("WINDOWS")
        )
        val result = AdaptiveModelBroker.choose(profile("ANDROID"), listOf(windowsOnly))
        assertNull(result.selected)
    }

    @Test fun rejectsCandidateWhenMemoryBudgetIsInsufficient() {
        val large = ModelRuntimeCandidate("large", 3L * 1024L * 1024L * 1024L, 4096)
        val result = AdaptiveModelBroker.choose(profile(totalGb = 4, availableGb = 1), listOf(large))
        assertNull(result.selected)
    }

    @Test fun wildcardPlatformIsCaseInsensitive() {
        val portable = ModelRuntimeCandidate(
            "portable", 200L * 1024L * 1024L, 512,
            supportedPlatforms = setOf("any")
        )
        assertEquals("portable", AdaptiveModelBroker.choose(profile("Android"), listOf(portable)).selected?.id)
    }

    @Test fun rejectsModelForIncompatibleCpuArchitecture() {
        val x86Only = ModelRuntimeCandidate(
            "x86-only", 200L * 1024L * 1024L, 512,
            supportedArchitectures = setOf("x86_64")
        )
        assertNull(AdaptiveModelBroker.choose(profile(), listOf(x86Only)).selected)
    }

    @Test fun recognizesEquivalentArm64ArchitectureNames() {
        val armModel = ModelRuntimeCandidate(
            "arm-model", 200L * 1024L * 1024L, 512,
            supportedArchitectures = setOf("aarch64")
        )
        assertEquals("arm-model", AdaptiveModelBroker.choose(
            profile().copy(cpuArchitecture = "arm64-v8a"), listOf(armModel)
        ).selected?.id)
    }

    @Test fun emptyCatalogReturnsExplicitDecision() {
        val result = AdaptiveModelBroker.choose(profile(), emptyList())
        assertNull(result.selected)
        assertTrue(result.reason.contains("Aucun modèle"))
    }
}
