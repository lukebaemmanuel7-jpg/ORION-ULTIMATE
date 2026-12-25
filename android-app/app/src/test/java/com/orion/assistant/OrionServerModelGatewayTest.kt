package com.orion.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.json.JSONObject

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
    fun documentUploadIsBoundedAndRequiresARealFileName() {
        assertEquals(true, OrionServerModelGateway.isValidDocumentUpload("notes.txt", 1))
        assertEquals(false, OrionServerModelGateway.isValidDocumentUpload("", 1))
        assertEquals(false, OrionServerModelGateway.isValidDocumentUpload("notes.txt", 0))
        assertEquals(
            false,
            OrionServerModelGateway.isValidDocumentUpload(
                "notes.txt", OrionServerModelGateway.MAX_DOCUMENT_UPLOAD_BYTES + 1
            )
        )
    }

    @Test
    fun onlyAnExtractedDocumentResultIsAcceptedFromServer() {
        val response = JSONObject()
            .put("status", "COMPLETED")
            .put("capability", "documents.parse")
            .put("result", JSONObject().put("status", "extracted").put("text", "Texte extrait"))
        assertEquals("Texte extrait", OrionServerModelGateway().parseDocumentResponse(response))
    }

    @Test
    fun unavailableOrUnsupportedServerDocumentResultFallsBackToLocalParser() {
        val unsupported = JSONObject()
            .put("status", "DOCUMENT_NOT_EXTRACTED")
            .put("capability", "documents.parse")
            .put("result", JSONObject().put("status", "unsupported").put("text", ""))
        assertEquals(null, OrionServerModelGateway().parseDocumentResponse(unsupported))
        val wrongCapability = JSONObject()
            .put("status", "COMPLETED")
            .put("capability", "calculator.simple")
            .put("result", JSONObject().put("status", "extracted").put("text", "not a document"))
        assertEquals(null, OrionServerModelGateway().parseDocumentResponse(wrongCapability))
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
