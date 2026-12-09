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
}
