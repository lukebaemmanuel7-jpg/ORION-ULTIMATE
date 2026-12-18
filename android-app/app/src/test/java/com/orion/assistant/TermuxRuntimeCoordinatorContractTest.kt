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
    @Test fun bearerTokenEndpointsAreRestrictedToExactIpv4Loopback() {
        assertTrue(TermuxRuntimeCoordinator.isSafeLoopbackEndpoint(
            "http://127.0.0.1:8002/api/status"
        ))
        listOf(
            "https://127.0.0.1:8002/api/status",
            "http://localhost:8002/api/status",
            "http://192.168.1.2:8002/api/status",
            "http://example.org:8002/api/status",
            "http://user@127.0.0.1:8002/api/status",
            "http://127.0.0.1:8002/api/status?redirect=1",
            "http://127.0.0.1:8002/api/status#fragment"
        ).forEach { assertFalse(TermuxRuntimeCoordinator.isSafeLoopbackEndpoint(it)) }
    }

    @Test fun defaultBridgeAndModelEndpointsMatchIpv4LoopbackListeners() {
        org.junit.Assert.assertEquals(
            "http://127.0.0.1:8002/api/status",
            TermuxRuntimeCoordinator.DEFAULT_BRIDGE_URL
        )
        org.junit.Assert.assertEquals(
            "http://127.0.0.1:8080/v1/models",
            TermuxRuntimeCoordinator.DEFAULT_MODEL_URL
        )
    }

    @Test fun modelCatalogueRequiresAtLeastOneNonBlankModelId() {
        assertFalse(TermuxRuntimeCoordinator.hasUsableModelPayload(null))
        assertFalse(TermuxRuntimeCoordinator.hasUsableModelPayload(org.json.JSONArray()))
        assertFalse(TermuxRuntimeCoordinator.hasUsableModelPayload(
            org.json.JSONArray().put(org.json.JSONObject().put("name", "missing-id"))
        ))
        assertTrue(TermuxRuntimeCoordinator.hasUsableModelPayload(
            org.json.JSONArray()
                .put(org.json.JSONObject().put("id", ""))
                .put(org.json.JSONObject().put("id", "qwen-local"))
        ))
    }

    @Test fun acceptsCompleteVersionedOperationalStatus() { assertTrue(valid()) }
    @Test fun acceptsKnownDisabledConversationHistory() { assertTrue(valid(historyStatePresent = true)) }
    @Test fun rejectsUnknownApiVersion() { assertFalse(valid(apiVersion = "2")) }
    @Test fun rejectsWrongServiceIdentity() { assertFalse(valid(service = "OTHER")) }
    @Test fun rejectsDegradedRuntime() { assertFalse(valid(runtimeState = "degraded", ready = false)) }
    @Test fun rejectsMissingMemoryHealth() { assertFalse(valid(memoryHealth = "unavailable")) }
    @Test fun rejectsUnavailableModel() { assertFalse(valid(modelAvailable = false)) }
    @Test fun rejectsUnavailableMemory() { assertFalse(valid(memoryAvailable = false)) }
    @Test fun rejectsMissingConversationState() { assertFalse(valid(historyStatePresent = false)) }
    @Test fun verifiesActionableHmacRuntimeIdentityAndPin() {
        val tokenBytes = ByteArray(32) { (it + 1).toByte() }
        val token = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes)
        val nonce = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24) { 7 })
        val runtimeId = "a".repeat(32)
        val timestamp = System.currentTimeMillis() / 1000L
        val message = "ORION-BRIDGE-IDENTITY-V1\n$nonce\n$runtimeId\n$timestamp"
            .toByteArray(Charsets.UTF_8)
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(tokenBytes, "HmacSHA256"))
        val proof = mac.doFinal(message).joinToString("") { "%02x".format(it) }

        assertTrue(TermuxRuntimeCoordinator.verifyIdentityProof(
            "ORION-BRIDGE-IDENTITY-V1", runtimeId, nonce, timestamp, proof,
            token, nonce, runtimeId
        ))
        assertFalse(TermuxRuntimeCoordinator.verifyIdentityProof(
            "ORION-BRIDGE-IDENTITY-V1", runtimeId, nonce, timestamp, proof,
            token, nonce, "b".repeat(32)
        ))
        assertFalse(TermuxRuntimeCoordinator.verifyIdentityProof(
            "ORION-BRIDGE-IDENTITY-V1", runtimeId, nonce, timestamp, proof,
            token, "differentnonceabcdefghijkl", runtimeId
        ))
    }

}
