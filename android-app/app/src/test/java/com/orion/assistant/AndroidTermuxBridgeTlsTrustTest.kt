package com.orion.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class AndroidTermuxBridgeTlsTrustTest {
    private fun store() = AndroidTermuxBridgeTlsTrust(
        AndroidEncryptedOrionPreferences(
            File(System.getProperty("java.io.tmpdir"), "orion-bridge-trust-test-${System.nanoTime()}.enc")
        )
    )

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
    fun tlsFactoryFailsClosedWithoutAnExplicitCertificatePin() {
        assertThrows(IllegalStateException::class.java) {
            store().sslSocketFactory()
        }
    }
}
