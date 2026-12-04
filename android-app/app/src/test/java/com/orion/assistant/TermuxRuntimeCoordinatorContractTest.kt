package com.orion.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxRuntimeCoordinatorContractTest {

    @Test
    fun acceptsCompleteOperationalStatus() {
        assertTrue(
            TermuxRuntimeCoordinator.isOperationalBridgePayload(
                ready = true,
                memoryHealth = "ok",
                historyStatePresent = true
            )
        )
    }

    @Test
    fun rejectsReachableButNotReadyBridge() {
        assertFalse(
            TermuxRuntimeCoordinator.isOperationalBridgePayload(
                ready = false,
                memoryHealth = "ok",
                historyStatePresent = true
            )
        )
    }

    @Test
    fun rejectsMissingMemoryHealth() {
        assertFalse(
            TermuxRuntimeCoordinator.isOperationalBridgePayload(
                ready = true,
                memoryHealth = "",
                historyStatePresent = true
            )
        )
    }

    @Test
    fun rejectsIncompleteStatusContract() {
        assertFalse(
            TermuxRuntimeCoordinator.isOperationalBridgePayload(
                ready = true,
                memoryHealth = "ok",
                historyStatePresent = false
            )
        )
    }
}
