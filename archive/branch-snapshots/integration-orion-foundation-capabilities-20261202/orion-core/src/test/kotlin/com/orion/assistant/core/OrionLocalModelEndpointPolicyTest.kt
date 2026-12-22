package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class OrionLocalModelEndpointPolicyTest {
    @Test fun acceptsOnlyExplicitLoopbackEndpoint() {
        assertEquals("http://localhost:8080", OrionLocalModelEndpointPolicy.normalize("http://localhost:8080"))
        assertEquals("http://127.0.0.1:8080", OrionLocalModelEndpointPolicy.normalize("http://127.0.0.1:8080/"))
        assertEquals("http://[::1]:8080", OrionLocalModelEndpointPolicy.normalize("http://[::1]:8080"))
    }
    @Test fun rejectsPublicLanCredentialsAndAlternatePorts() {
        listOf("https://localhost:8080", "http://192.168.1.10:8080", "http://example.org:8080", "http://user:pass@localhost:8080", "http://localhost:8081", "http://localhost:8080/v1").forEach { endpoint ->
            try { OrionLocalModelEndpointPolicy.normalize(endpoint); fail("Should reject: $endpoint") }
            catch (_: IllegalArgumentException) { /* expected */ }
        }
    }
}