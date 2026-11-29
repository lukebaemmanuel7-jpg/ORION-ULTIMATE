package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Paths

class AdaptiveRuntimeTest {
    private fun profile(
        platform: String = "ANDROID",
        totalGb: Long = 4,
        availableMb: Long = 1400,
        lowMemory: Boolean = false,
        processors: Int = 8,
        thermal: Int = 0,
        powerSave: Boolean = false
    ) = RuntimeCapabilityProfile(
        platform = platform,
        deviceName = "Test node",
        osVersion = "test",
        cpuArchitecture = "arm64",
        logicalProcessors = processors,
        totalRamBytes = totalGb * 1024L * 1024L * 1024L,
        availableRamBytes = availableMb * 1024L * 1024L,
        lowMemory = lowMemory,
        totalStorageBytes = 64L * 1024L * 1024L * 1024L,
        freeStorageBytes = 16L * 1024L * 1024L * 1024L,
        gpuRenderer = null,
        npuStatus = "unknown",
        batteryPercent = 80,
        charging = false,
        thermalStatus = "NORMAL",
        thermalSeverity = thermal,
        powerSaveMode = powerSave,
        networkTransport = "WI-FI"
    )

    @Test fun lowMemorySelectsEco() {
        assertEquals(OrionPerformanceMode.ECO, AdaptiveResourcePolicy.recommendMode(profile(lowMemory = true)))
    }

    @Test fun powerSaverSelectsEco() {
        assertEquals(OrionPerformanceMode.ECO, AdaptiveResourcePolicy.recommendMode(profile(powerSave = true)))
    }

    @Test fun strongHostSelectsPerformanceButNeverMaximumAutomatically() {
        val strong = profile(totalGb = 32, availableMb = 12 * 1024, processors = 12)
        assertEquals(OrionPerformanceMode.PERFORMANCE, AdaptiveResourcePolicy.recommendMode(strong))
        assertFalse(AdaptiveResourcePolicy.recommendMode(strong) == OrionPerformanceMode.MAXIMUM)
    }

    @Test fun rejectsUnknownMemoryAndInvalidContext() {
        val unknown = profile().copy(totalRamBytes = 0L, availableRamBytes = 0L)
        assertFalse(AdaptiveResourcePolicy.assessModelLoad(unknown, 400L * 1024 * 1024, 512).allowed)
        assertFalse(AdaptiveResourcePolicy.assessModelLoad(profile(), 400L * 1024 * 1024, 9000).allowed)
    }

    @Test fun acceptsSmallModelWithinBudget() {
        val result = AdaptiveResourcePolicy.assessModelLoad(profile(availableMb = 1600), 480L * 1024 * 1024, 640)
        assertTrue(result.reason, result.allowed)
    }

    @Test fun rejectsModelWhenBudgetIsInsufficientOrThermalStateCritical() {
        assertFalse(AdaptiveResourcePolicy.assessModelLoad(profile(availableMb = 700), 1100L * 1024 * 1024, 640).allowed)
        assertFalse(AdaptiveResourcePolicy.assessModelLoad(profile(thermal = 4), 200L * 1024 * 1024, 512).allowed)
    }

    @Test fun brokerSelectsHighestQualityCandidateThatFits() {
        val candidates = listOf(
            ModelRuntimeCandidate("small", 300L * 1024 * 1024, 512, qualityRank = 1),
            ModelRuntimeCandidate("better", 450L * 1024 * 1024, 640, qualityRank = 3),
            ModelRuntimeCandidate("too-large", 2L * 1024 * 1024 * 1024, 2048, qualityRank = 10)
        )
        val decision = AdaptiveModelBroker.choose(profile(availableMb = 1800), candidates)
        assertEquals("better", decision.selected?.id)
        assertNotNull(decision.assessment)
    }

    @Test fun brokerRejectsUnsupportedPlatform() {
        val candidate = ModelRuntimeCandidate("android-only", 200L * 1024 * 1024, 512, supportedPlatforms = setOf("ANDROID"))
        assertTrue(AdaptiveModelBroker.choose(profile(platform = "WINDOWS"), listOf(candidate)).selected == null)
    }

    @Test fun localNodeIsPreferredWhenItFits() {
        val model = ModelRuntimeCandidate("tiny", 200L * 1024 * 1024, 512)
        val remote = OrionNodeCandidate("pc", profile(platform = "WINDOWS", totalGb = 32, availableMb = 12000), true, true)
        val plan = NodeFederationPlanner.plan(profile(availableMb = 1800), model, listOf(remote))
        assertEquals(OrionExecutionTarget.LOCAL, plan.target)
        assertFalse(plan.requiresUserApproval)
    }

    @Test fun remoteNodeRequiresPairingAndExplicitApproval() {
        val model = ModelRuntimeCandidate("medium", 900L * 1024 * 1024, 640)
        val local = profile(availableMb = 700)
        val remoteProfile = profile(platform = "WINDOWS", totalGb = 32, availableMb = 12000)
        val unpaired = NodeFederationPlanner.plan(local, model, listOf(
            OrionNodeCandidate("unpaired-pc", remoteProfile, reachable = true, paired = false)
        ))
        assertEquals(OrionExecutionTarget.UNAVAILABLE, unpaired.target)

        val paired = NodeFederationPlanner.plan(local, model, listOf(
            OrionNodeCandidate("paired-pc", remoteProfile, reachable = true, paired = true)
        ))
        assertEquals(OrionExecutionTarget.REMOTE_PENDING_APPROVAL, paired.target)
        assertEquals("paired-pc", paired.nodeId)
        assertTrue(paired.requiresUserApproval)
    }

    @Test fun desktopProfilerReturnsExplicitJvmProfile() {
        val profile = DesktopCapabilityProfiler.collect(Paths.get(System.getProperty("user.home")))
        assertTrue(profile.platform in setOf("WINDOWS", "LINUX", "OTHER"))
        assertTrue(profile.logicalProcessors >= 1)
        assertTrue(profile.thermalSeverity == -1)
        assertEquals(null, profile.gpuMemoryBytes)
    }
}
