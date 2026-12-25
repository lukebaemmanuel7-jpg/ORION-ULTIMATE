package com.orion.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidTermuxBridgeTlsTrustTest {
    private class MemoryPreferences : OrionBridgeTrustPreferences {
        private val values = linkedMapOf<String, String>()
        override fun getString(name: String, defaultValue: String?): String? =
            values[name] ?: defaultValue
        override fun putStrings(updates: Map<String, String>) { values.putAll(updates) }
        override fun removeStrings(names: Set<String>) { names.forEach { values.remove(it) } }
    }

    private fun store() = AndroidTermuxBridgeTlsTrust(MemoryPreferences())

    @Test
    fun bridgePairingIsNotProvisionedByDefault() {
        assertFalse(store().isProvisioned())
    }

    @Test
    fun invalidPairingTokenIsRejectedBeforePersistence() {
        assertThrows(IllegalArgumentException::class.java) {
            store().provision("not-a-token", "a".repeat(64))
        }
    }

    @Test
    fun invalidCertificateFingerprintIsRejectedBeforePersistence() {
        assertThrows(IllegalArgumentException::class.java) {
            store().provision("A".repeat(43), "not-a-sha256-fingerprint")
        }
    }


    @Test
    fun explicitPairingPersistsTokenAndCertificatePinTogether() {
        val trust = store()
        val token = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32) { it.toByte() })
        val pin = "ab".repeat(32)
        trust.provision(token, pin)
        assertTrue(trust.isProvisioned())
        assertEquals(token, trust.bridgeTokenProvider().invoke())
        assertEquals(pin, trust.certificateFingerprint())
    }

    @Test
    fun clearingPairingRemovesBothTokenAndCertificatePin() {
        val trust = store()
        val token = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32) { it.toByte() })
        trust.provision(token, "cd".repeat(32))
        trust.clear()
        assertFalse(trust.isProvisioned())
        assertEquals(null, trust.certificateFingerprint())
        assertThrows(IllegalStateException::class.java) {
            trust.bridgeTokenProvider().invoke()
        }
        assertThrows(IllegalStateException::class.java) {
            trust.sslSocketFactory()
        }
    }

    @Test
    fun nonCanonicalBase64TokenIsRejected() {
        val token = "A".repeat(42) + "B"
        assertThrows(IllegalArgumentException::class.java) {
            store().provision(token, "ef".repeat(32))
        }
    }

    @Test
    fun tlsFactoryFailsClosedWithoutAnExplicitCertificatePin() {
        assertThrows(IllegalStateException::class.java) {
            store().sslSocketFactory()
        }
    }
}
