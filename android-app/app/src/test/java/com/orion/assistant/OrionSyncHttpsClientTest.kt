package com.orion.assistant

import org.junit.Assert.assertThrows
import org.junit.Test

class OrionSyncHttpsClientTest {
    @Test fun rejectsPlainHttpAndUnapprovedPaths() {
        val client = OrionSyncHttpsClient()
        assertThrows(IllegalArgumentException::class.java) {
            client.postSignedEnvelope("http://127.0.0.1/v1/sync/inbox", byteArrayOf(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            client.postSignedEnvelope("https://example.org/other", byteArrayOf(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            client.postSignedEnvelope("https://user:pass@example.org/v1/sync/inbox", byteArrayOf(1))
        }
    }

    @Test fun rejectsEmptyAndOversizedEnvelope() {
        val client = OrionSyncHttpsClient()
        assertThrows(IllegalArgumentException::class.java) {
            client.postSignedEnvelope("https://example.org/v1/sync/inbox", byteArrayOf())
        }
        assertThrows(IllegalArgumentException::class.java) {
            client.postSignedEnvelope("https://example.org/v1/sync/inbox", ByteArray(2 * 1024 * 1024 + 1))
        }
    }
}
