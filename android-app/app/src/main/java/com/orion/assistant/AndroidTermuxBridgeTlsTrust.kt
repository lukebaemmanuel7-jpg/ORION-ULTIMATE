package com.orion.assistant

import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Explicitly provisioned Android trust for the local Termux federation bridge.
 *
 * The bridge bearer and the SHA-256 fingerprint of the exact Termux TLS leaf
 * certificate are stored together in the existing Android-Keystore-encrypted
 * preferences file. This is pinning, not trust-on-first-use: callers must only
 * provision a fingerprint obtained through an independently authenticated
 * pairing process. Hostname verification remains enabled by HttpsURLConnection.
 */
interface OrionBridgeTrustPreferences {
    fun getString(name: String, defaultValue: String? = null): String?
    fun putStrings(updates: Map<String, String>)
    fun removeStrings(names: Set<String>)
}

class AndroidTermuxBridgeTlsTrust(
    private val preferences: OrionBridgeTrustPreferences
) {
    fun provision(pairingToken: String, serverCertificateSha256: String) {
        require(isCanonicalToken(pairingToken)) {
            "Jeton bridge Termux invalide ou non canonique."
        }
        val normalizedFingerprint = serverCertificateSha256.lowercase()
        require(FINGERPRINT_PATTERN.matches(normalizedFingerprint)) {
            "Empreinte SHA-256 du certificat Termux invalide."
        }
        preferences.putStrings(
            mapOf(
                TOKEN_KEY to pairingToken,
                CERTIFICATE_PIN_KEY to normalizedFingerprint
            )
        )
    }

    fun clear() {
        preferences.removeStrings(setOf(TOKEN_KEY, CERTIFICATE_PIN_KEY))
    }

    fun isProvisioned(): Boolean = runCatching {
        val token = preferences.getString(TOKEN_KEY) ?: return false
        val pin = preferences.getString(CERTIFICATE_PIN_KEY) ?: return false
        isCanonicalToken(token) && FINGERPRINT_PATTERN.matches(pin)
    }.getOrDefault(false)

    fun certificateFingerprint(): String? = runCatching {
        preferences.getString(CERTIFICATE_PIN_KEY)?.takeIf { FINGERPRINT_PATTERN.matches(it) }
    }.getOrNull()

    private fun isCanonicalToken(token: String): Boolean = runCatching {
        if (!TOKEN_PATTERN.matches(token)) return false
        val decoded = java.util.Base64.getUrlDecoder().decode(token)
        decoded.size == 32 &&
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(decoded) == token
    }.getOrDefault(false)

    fun bridgeTokenProvider(): () -> String = {
        val token = preferences.getString(TOKEN_KEY)
            ?: throw IllegalStateException("Le pont Termux n'est pas appairé.")
        require(isCanonicalToken(token)) { "Jeton bridge Termux invalide." }
        token
    }

    fun sslSocketFactory(): SSLSocketFactory {
        val pin = preferences.getString(CERTIFICATE_PIN_KEY)
            ?: throw IllegalStateException("Le certificat TLS Termux n'est pas épinglé.")
        require(FINGERPRINT_PATTERN.matches(pin)) {
            "Empreinte TLS Termux stockée invalide."
        }
        val expected = decodeHex(pin)
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                throw CertificateException("Les certificats clients ne sont pas acceptés sur ce canal.")
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                val leaf = chain.firstOrNull()
                    ?: throw CertificateException("Chaîne de certificat Termux absente.")
                try {
                    leaf.checkValidity()
                } catch (error: Exception) {
                    throw CertificateException("Certificat TLS Termux expiré ou pas encore valide.", error)
                }
                val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
                if (!MessageDigest.isEqual(expected, actual)) {
                    throw CertificateException("Empreinte TLS Termux différente de l'appairage.")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        return SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), SecureRandom())
        }.socketFactory
    }

    private fun decodeHex(value: String): ByteArray =
        ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }

    private companion object {
        const val TOKEN_KEY = "termux_bridge_token"
        const val CERTIFICATE_PIN_KEY = "termux_bridge_tls_sha256"
        val TOKEN_PATTERN = Regex("[A-Za-z0-9_-]{43}")
        val FINGERPRINT_PATTERN = Regex("[a-f0-9]{64}")
    }
}
