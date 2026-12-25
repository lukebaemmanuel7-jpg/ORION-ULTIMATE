package com.orion.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OrionServerModelGatewayTest {
    @Test
    fun defaultEndpointUsesDedicatedIpv4LoopbackPort() {
        assertEquals(
            "http://127.0.0.1:8004",
            OrionServerModelGateway.normalizeLocalBaseUrl(
                OrionServerModelGateway.DEFAULT_BASE_URL
            )
        )
    }

    @Test
    fun explicitLoopbackPortIsPreserved() {
        assertEquals(
            "http://127.0.0.1:18004",
            OrionServerModelGateway.normalizeLocalBaseUrl("http://127.0.0.1:18004/")
        )
    }

    @Test
    fun remoteHostsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            OrionServerModelGateway.normalizeLocalBaseUrl("http://192.168.1.10:8004")
        }
    }

    @Test
    fun httpsAndUserInfoAreRejectedByTheSameDeviceContract() {
        assertThrows(IllegalArgumentException::class.java) {
            OrionServerModelGateway.normalizeLocalBaseUrl("https://127.0.0.1:8004")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OrionServerModelGateway.normalizeLocalBaseUrl("http://user@127.0.0.1:8004")
        }
    }
}
