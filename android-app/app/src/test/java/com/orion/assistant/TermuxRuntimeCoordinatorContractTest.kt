package com.orion.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxRuntimeCoordinatorContractTest {
    private fun valid(
        apiVersion: String? = "1", service: String? = "ORION",
        runtimeState: String? = "ready", ready: Boolean = true,
        memoryHealth: String? = "ok", modelAvailable: Boolean = true,
        memoryAvailable: Boolean = true, historyStatePresent: Boolean = true
    ) = TermuxRuntimeCoordinator.isOperationalBridgePayload(
        apiVersion, service, runtimeState, ready, memoryHealth,
        modelAvailable, memoryAvailable, historyStatePresent
    )
    @Test fun acceptsCompleteVersionedOperationalStatus() { assertTrue(valid()) }
    @Test fun acceptsKnownDisabledConversationHistory() { assertTrue(valid(historyStatePresent = true)) }
    @Test fun rejectsUnknownApiVersion() { assertFalse(valid(apiVersion = "2")) }
    @Test fun rejectsWrongServiceIdentity() { assertFalse(valid(service = "OTHER")) }
    @Test fun rejectsDegradedRuntime() { assertFalse(valid(runtimeState = "degraded", ready = false)) }
    @Test fun rejectsMissingMemoryHealth() { assertFalse(valid(memoryHealth = "unavailable")) }
    @Test fun rejectsUnavailableModel() { assertFalse(valid(modelAvailable = false)) }
    @Test fun rejectsUnavailableMemory() { assertFalse(valid(memoryAvailable = false)) }
    @Test fun rejectsMissingConversationState() { assertFalse(valid(historyStatePresent = false)) }
}
