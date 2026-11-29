package com.orion.assistant.core

import java.security.KeyPairGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PortableDataTrustedIndexEnvelopeTest {
    private val hash = "c".repeat(64)
    private fun keys() = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    @Test fun signedBaselineRoundTripsOnlyWithPinnedKey() {
        val pair = keys()
        val files = mapOf("data/memory/profile.bin" to PortableDataExpectedFile(42, hash))
        val bytes = PortableDataTrustedIndexEnvelope.encodeSigned(files, 7, 1_800_000_000_000L, pair.private, pair.public)
        assertNotNull(bytes)
        val decoded = PortableDataTrustedIndexEnvelope.decodeAndVerify(bytes, pair.public, 7)
        assertNotNull(decoded)
        assertEquals(7L, decoded.generation)
        assertEquals(1_800_000_000_000L, decoded.createdAtEpochMillis)
        assertEquals(files, decoded.files)
    }

    @Test fun rejectsWrongKeyTamperingAndRollbackGeneration() {
        val trusted = keys()
        val other = keys()
        val bytes = PortableDataTrustedIndexEnvelope.encodeSigned(
            mapOf("data/memory/profile.bin" to PortableDataExpectedFile(42, hash)),
            9, 1_800_000_000_000L, trusted.private, trusted.public
        )!!
        assertNull(PortableDataTrustedIndexEnvelope.decodeAndVerify(bytes, other.public))
        assertNull(PortableDataTrustedIndexEnvelope.decodeAndVerify(bytes, trusted.public, 10))
        val tampered = bytes.copyOf().also { it[it.lastIndex - 3] = if (it[it.lastIndex - 3] == 'A'.code.toByte()) 'B'.code.toByte() else 'A'.code.toByte() }
        assertNull(PortableDataTrustedIndexEnvelope.decodeAndVerify(tampered, trusted.public))
    }

    @Test fun rejectsMismatchedSigningKeyPairAndInvalidGeneration() {
        val a = keys()
        val b = keys()
        val files = mapOf("data/memory/profile.bin" to PortableDataExpectedFile(42, hash))
        assertNull(PortableDataTrustedIndexEnvelope.encodeSigned(files, 1, 1, a.private, b.public))
        assertNull(PortableDataTrustedIndexEnvelope.encodeSigned(files, 0, 1, a.private, a.public))
        assertNull(PortableDataTrustedIndexEnvelope.encodeSigned(files, 1, 0, a.private, a.public))
    }
}
