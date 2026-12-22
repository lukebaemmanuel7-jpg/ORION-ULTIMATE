package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionModelRouterDiagnosticsCapabilityTest {
    @Test
    fun capabilityReportsObservedRouterCooldownWithoutClaimingReadiness() {
        var now = 1_000L
        val router = OrionModelGatewayRouter(
            candidates = listOf(
                OrionModelCandidate(
                    id = "local-test",
                    gateway = object : OrionModelGateway {
                        override fun generate(request: OrionModelRequest): OrionModelResult? = null
                    }
                )
            ),
            failuresBeforeCooldown = 1,
            cooldownMillis = 10_000L,
            clockMillis = { now }
        )
        router.generate(
            OrionModelRequest(userMessage = "test", conversation = emptyList(),
                memories = emptyList(), knowledge = emptyList())
        )

        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        assertTrue(OrionModelRouterDiagnosticsCapability.register(registry) {
            router.healthSnapshot()
        })
        val result = registry.execute(
            OrionCapabilityRequest(OrionModelRouterDiagnosticsCapability.ID)
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("1", result.data["candidate_count"])
        assertEquals("local-test", result.data["candidate_ids"])
        assertEquals("1", result.data["cooldown_count"])
        assertEquals("false", result.data["readiness_claimed"])

        now += 10_001L
        assertEquals(false, router.healthSnapshot().getValue("local-test").coolingDown)
    }

    @Test
    fun emptyRouterSnapshotIsRepresentedWithoutInventedCandidates() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        assertTrue(OrionModelRouterDiagnosticsCapability.register(registry) { emptyMap() })
        val result = registry.execute(
            OrionCapabilityRequest(OrionModelRouterDiagnosticsCapability.ID)
        )

        assertEquals("0", result.data["candidate_count"])
        assertEquals("", result.data["candidate_ids"])
        assertEquals("false", result.data["readiness_claimed"])
    }
}
