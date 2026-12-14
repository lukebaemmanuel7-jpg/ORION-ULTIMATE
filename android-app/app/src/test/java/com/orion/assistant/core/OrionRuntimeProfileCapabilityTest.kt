package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionRuntimeProfileCapabilityTest {
    @Test
    fun registeredCapabilityReturnsObservedRuntimeValuesThroughCoreGate() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        val profile = OrionRuntimeProfile(
            totalRamBytes = 4_000L,
            availableRamBytes = 1_500L,
            availableStorageBytes = 8_000L,
            cpuCores = 8,
            supportedAbis = setOf("arm64-v8a"),
            batteryPercent = 73,
            thermalStatus = 1,
            networkAvailable = true
        )

        assertTrue(OrionRuntimeProfileCapability.register(registry) { profile })
        val result = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            capabilityRegistry = registry
        ).executeCapability(OrionCapabilityRequest(OrionRuntimeProfileCapability.ID))

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("true", result.data["available"])
        assertEquals("1500", result.data["available_ram_bytes"])
        assertEquals("8", result.data["cpu_cores"])
        assertEquals("arm64-v8a", result.data["supported_abis"])
        assertEquals("73", result.data["battery_percent"])
        assertEquals("true", result.data["network_available"])
    }

    @Test
    fun unavailableProbeIsReportedAsUnavailableNotInventedValues() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        assertTrue(OrionRuntimeProfileCapability.register(registry) { null })

        val result = registry.execute(
            OrionCapabilityRequest(OrionRuntimeProfileCapability.ID)
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("false", result.data["available"])
        assertEquals("runtime_profile_unavailable", result.data["reason"])
        assertTrue("Unknown metrics must not be fabricated", result.data.size == 2)
    }

    @Test
    fun duplicateRegistrationIsRejected() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        assertTrue(OrionRuntimeProfileCapability.register(registry) { null })
        assertEquals(
            false,
            OrionRuntimeProfileCapability.register(registry) { null }
        )
    }
}
