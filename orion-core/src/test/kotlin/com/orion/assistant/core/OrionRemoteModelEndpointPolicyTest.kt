package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class OrionRemoteModelEndpointPolicyTest {
    @Test fun normalizesHttpsApiRoots() {
        assertEquals("https://api.example.org/v1", OrionRemoteModelEndpointPolicy.normalize("https://api.example.org/v1/"))
        assertEquals("https://api.example.org", OrionRemoteModelEndpointPolicy.normalize("https://api.example.org"))
    }
    @Test fun rejectsHttpCredentialsQueriesAndUnsupportedPaths() {
        listOf("http://api.example.org/v1", "https://user:pass@api.example.org/v1", "https://api.example.org/v1?key=x", "https://api.example.org/custom/path").forEach { endpoint ->
            try { OrionRemoteModelEndpointPolicy.normalize(endpoint); fail("Should reject: $endpoint") }
            catch (_: IllegalArgumentException) { /* expected */ }
        }
    }
}