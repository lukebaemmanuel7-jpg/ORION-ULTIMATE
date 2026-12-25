package com.orion.assistant

import javax.net.ssl.SSLContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class AndroidOrionFederationRevocationHttpsTransportTest {
    private fun transport() = AndroidOrionFederationRevocationHttpsTransport(
        allowedEndpointHost = "127.0.0.1",
        sslSocketFactory = SSLContext.getDefault().socketFactory,
        bridgeTokenProvider = { "A".repeat(43) }
    )

    @Test
    fun acceptsOnlyTheProvisionedTermuxHost() {
        val uri = transport().validateEndpoint(
            "https://127.0.0.1:8443/api/federation/revocations"
        )
        assertEquals("127.0.0.1", uri.host)
        assertEquals(8443, uri.port)
    }

    @Test
    fun rejectsAnotherHttpsHostBeforeSendingTheBridgeToken() {
        assertThrows(IllegalArgumentException::class.java) {
            transport().validateEndpoint(
                "https://attacker.example/api/federation/revocations"
            )
        }
    }

    @Test
    fun rejectsHttpUserInfoQueryFragmentAndUnexpectedPaths() {
        val client = transport()
        val invalid = listOf(
            "http://127.0.0.1:8443/api/federation/revocations",
            "https://user@127.0.0.1:8443/api/federation/revocations",
            "https://127.0.0.1:8443/api/federation/revocations?next=https://attacker.example",
            "https://127.0.0.1:8443/api/federation/revocations#fragment",
            "https://127.0.0.1:8443/other"
        )
        invalid.forEach { endpoint ->
            assertThrows(IllegalArgumentException::class.java) {
                client.validateEndpoint(endpoint)
            }
        }
    }

    @Test
    fun rejectsUntrustedDestinationBeforeRetrievingBridgeToken() {
        var tokenRequested = false
        val client = AndroidOrionFederationRevocationHttpsTransport(
            allowedEndpointHost = "127.0.0.1",
            sslSocketFactory = SSLContext.getDefault().socketFactory,
            bridgeTokenProvider = {
                tokenRequested = true
                "A".repeat(43)
            }
        )
        assertThrows(IllegalArgumentException::class.java) {
            client.exchange(
                "https://attacker.example/api/federation/revocations",
                byteArrayOf(1)
            )
        }
        assertFalse(tokenRequested)
    }

    @Test
    fun rejectsInvalidConfiguredHost() {
        assertThrows(IllegalArgumentException::class.java) {
            AndroidOrionFederationRevocationHttpsTransport(
                allowedEndpointHost = "https://127.0.0.1",
                sslSocketFactory = SSLContext.getDefault().socketFactory,
                bridgeTokenProvider = { "A".repeat(43) }
            )
        }
    }
}
