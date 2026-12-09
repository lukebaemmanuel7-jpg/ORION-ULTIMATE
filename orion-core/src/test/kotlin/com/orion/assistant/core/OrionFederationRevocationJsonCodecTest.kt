package com.orion.assistant.core

import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class OrionFederationRevocationJsonCodecTest {
    @Test
    fun canonicalWireRoundTripPreservesSignedTranscript() {
        val publicKey = "orion-test-public-key".toByteArray()
        val issuer = OrionFederatedDevice(
            deviceId = "android-issuer-0001",
            displayName = "ORION Android",
            signingKeyId = MessageDigest.getInstance("SHA-256").digest(publicKey)
                .joinToString("") { "%02x".format(it) },
            signingPublicKey = publicKey
        )
        val event = OrionFederationRevocation(
            issuer = issuer,
            targetDeviceId = "termux-target-0001",
            targetSigningKeyId = "a".repeat(64),
            eventId = "123e4567-e89b-12d3-a456-426614174000",
            registryVersion = 7L,
            issuedAtEpochSeconds = 1_800_000_000L,
            signature = ByteArray(64) { 7 }
        )
        val encoded = OrionFederationRevocationJsonCodec.encode(event)
        val decoded = OrionFederationRevocationJsonCodec.decode(encoded)
        assertEquals(event.issuer.signingKeyId, decoded.issuer.signingKeyId)
        assertArrayEquals(event.issuer.signingPublicKey, decoded.issuer.signingPublicKey)
        assertEquals(event.targetDeviceId, decoded.targetDeviceId)
        assertEquals(event.targetSigningKeyId, decoded.targetSigningKeyId)
        assertEquals(event.eventId, decoded.eventId)
        assertArrayEquals(event.signingPayload(), decoded.signingPayload())
        assertArrayEquals(encoded, OrionFederationRevocationJsonCodec.encode(decoded))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonCanonicalWireBytes() {
        val publicKey = byteArrayOf(1, 2, 3)
        val issuer = OrionFederatedDevice(
            "android-issuer-0001", "ORION",
            MessageDigest.getInstance("SHA-256").digest(publicKey)
                .joinToString("") { "%02x".format(it) },
            publicKey
        )
        val event = OrionFederationRevocation(
            issuer, "termux-target-0001", "a".repeat(64),
            "123e4567-e89b-12d3-a456-426614174000", 1L, 1L, ByteArray(64)
        )
        OrionFederationRevocationJsonCodec.decode(
            OrionFederationRevocationJsonCodec.encode(event) + byteArrayOf(0x20)
        )
    }
    @Test
    fun sharedGoldenVectorMatchesCanonicalJsonTranscriptAndDigest() {
        val fixture = requireNotNull(javaClass.getResourceAsStream(
            "/federation/revocation-v1-golden.json"
        )).bufferedReader(Charsets.UTF_8).use {
            com.fasterxml.jackson.databind.ObjectMapper().readTree(it.readText())
        }
        val publicKey = "orion-cross-platform-vector-public-key".toByteArray(Charsets.UTF_8)
        val issuer = OrionFederatedDevice(
            "android-issuer-0001",
            "ORION Électronique",
            "047f4afa5919a8a9d55a6310289c2d2bf49b0eb2a926af37bd8b65c9055bc3e8",
            publicKey
        )
        val event = OrionFederationRevocation(
            issuer,
            "termux-target-0001",
            "a".repeat(64),
            "123e4567-e89b-12d3-a456-426614174000",
            7L,
            1_800_000_000L,
            ByteArray(64) { it.toByte() }
        )
        val expectedJson = fixture.requiredText("canonical_json")
        val expectedTranscript = fixture.requiredText("signing_transcript")
        val encoded = OrionFederationRevocationJsonCodec.encode(event)
        assertEquals("ORION-FEDERATION-REVOCATION-V1", fixture.requiredText("protocol"))
        assertEquals(expectedJson, encoded.toString(Charsets.UTF_8))
        assertEquals(expectedTranscript, event.signingPayload().toString(Charsets.UTF_8))
        assertEquals(fixture.requiredText("sha256"),
            MessageDigest.getInstance("SHA-256").digest(encoded)
                .joinToString("") { "%02x".format(it) })
        val decoded = OrionFederationRevocationJsonCodec.decode(expectedJson.toByteArray(Charsets.UTF_8))
        assertArrayEquals(event.signingPayload(), decoded.signingPayload())
    }

    private fun com.fasterxml.jackson.databind.JsonNode.requiredText(name: String): String {
        val value = get(name)
        require(value != null && value.isTextual)
        return value.textValue()
    }

}
