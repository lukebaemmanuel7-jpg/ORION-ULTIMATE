package com.orion.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TermuxQwenModelGatewayTest {
    @Test
    fun defaultsToTheSameIpv4LoopbackEndpointAsTheTermuxModelServer() {
        assertEquals(
            "http://127.0.0.1:8080",
            TermuxQwenModelGateway.DEFAULT_BASE_URL
        )
        assertEquals(
            "http://127.0.0.1:8080",
            TermuxQwenModelGateway.normalizeLocalBaseUrl("http://127.0.0.1:8080/")
        )
    }

    @Test
    fun refusesRemoteHostsBeforeAnyBearerTokenCanBeSent() {
        listOf(
            "http://example.com:8080",
            "https://127.0.0.1:8080",
            "http://localhost:8080",
            "http://192.168.1.10:8080",
            "http://user@127.0.0.1:8080",
            "http://127.0.0.1:8080/v1"
        ).forEach { address ->
            assertThrows(IllegalArgumentException::class.java) {
                TermuxQwenModelGateway.normalizeLocalBaseUrl(address)
            }
        }
    }

    @Test
    fun permitsAnExplicitLocalhostOnlyPort() {
        assertEquals(
            "http://127.0.0.1:18080",
            TermuxQwenModelGateway.normalizeLocalBaseUrl("http://127.0.0.1:18080")
        )
    }
}
