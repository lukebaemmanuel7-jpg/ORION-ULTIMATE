package com.orion.assistant

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.security.interfaces.ECPublicKey
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject
import android.util.Base64

data class OrionSyncPollAuthorization(val deviceId: String, val keyId: String, val recipientDeviceId: String, val nonce: String, val signatureBase64: String)

data class OrionSyncPeerIdentity(
    val deviceId: String,
    val displayName: String,
    val keyId: String,
    val signingPublicKey: ByteArray,
    val agreementPublicKey: ByteArray,
    val fingerprint: String
)

/**
 * Hardware-backed (when supported by the device) P-256 identity for ORION sync.
 * The private keys are non-exportable and remain inside Android Keystore.
 * Public-key exchange and peer approval must be performed out-of-band.
 */
class OrionSyncKeystoreIdentity(
    private val signingAlias: String = "orion_sync_signing_p256_v1",
    private val agreementAlias: String = "orion_sync_agreement_p256_v1"
) {
    private val store: KeyStore
        get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun ensureKeys() {
        val keyStore = store
        if (!keyStore.containsAlias(signingAlias)) {
            val generator = KeyPairGenerator.getInstance("EC", "AndroidKeyStore")
            generator.initialize(KeyGenParameterSpec.Builder(
                signingAlias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            ).setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256).build())
            generator.generateKeyPair()
        }
        if (!keyStore.containsAlias(agreementAlias)) {
            check(Build.VERSION.SDK_INT >= 31) {
                "L'accord ECDH Android Keystore exige Android 12 ou ultérieur."
            }
            val generator = KeyPairGenerator.getInstance("EC", "AndroidKeyStore")
            generator.initialize(KeyGenParameterSpec.Builder(
                agreementAlias,
                KeyProperties.PURPOSE_AGREE_KEY
            ).setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).build())
            generator.generateKeyPair()
        }
    }

    fun signingPublicKey(): ByteArray = publicKey(signingAlias)
    fun agreementPublicKey(): ByteArray = publicKey(agreementAlias)

    fun createPollAuthorization(deviceId: String, keyId: String, recipientDeviceId: String): OrionSyncPollAuthorization {
        require(deviceId.matches(Regex("[A-Za-z0-9_.-]{1,128}")) && keyId.matches(Regex("[A-Za-z0-9_.-]{1,128}")) && recipientDeviceId.matches(Regex("[A-Za-z0-9_.-]{1,128}")))
        val nonceBytes = ByteArray(24).also(java.security.SecureRandom()::nextBytes)
        val nonce = Base64.encodeToString(nonceBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val canonical = listOf("ORION-SYNC-POLL-v1", "GET", "/v1/sync/outbox",
            deviceId, keyId, recipientDeviceId, nonce).joinToString(10.toChar().toString()).toByteArray(Charsets.UTF_8)
        return OrionSyncPollAuthorization(deviceId, keyId, recipientDeviceId, nonce,
            Base64.encodeToString(sign(canonical), Base64.NO_WRAP))
    }

    /** Public-only pairing payload suitable for QR or manual transfer. */
    fun pairingBundle(deviceId: String, displayName: String): String {
        require(deviceId.matches(Regex("[A-Za-z0-9_.-]{1,128}")) && displayName.length in 1..120)
        ensureKeys()
        return JSONObject()
            .put("version", 1)
            .put("device_id", deviceId)
            .put("display_name", displayName)
            .put("key_id", "android-keystore-p256-v1")
            .put("signing_public_key_base64", Base64.encodeToString(signingPublicKey(), Base64.NO_WRAP))
            .put("agreement_public_key_base64", Base64.encodeToString(agreementPublicKey(), Base64.NO_WRAP))
            .put("fingerprint_sha256", fingerprint())
            .toString()
    }

    fun fingerprint(): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(signingPublicKey() + agreementPublicKey())
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun sign(canonicalMessage: ByteArray): ByteArray {
        ensureKeys()
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(store.getKey(signingAlias, null) as java.security.PrivateKey)
            update(canonicalMessage)
            sign()
        }
    }

    fun verifyPeerSignature(peerSigningPublicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean =
        runCatching {
            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(peerSigningPublicKey))
            require(publicKey is ECPublicKey && publicKey.params.order.bitLength() == 256)
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(publicKey)
                update(message)
                verify(signature)
            }
        }.getOrDefault(false)

    /** ECDH + HKDF-SHA256. The same salt/session must be used by both approved peers. */
    fun deriveSessionKey(peerAgreementPublicKey: ByteArray, salt: ByteArray, sessionId: String): ByteArray {
        require(salt.size == 32 && sessionId.length in 16..128)
        ensureKeys()
        val peer = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(peerAgreementPublicKey))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(store.getKey(agreementAlias, null) as java.security.PrivateKey)
        agreement.doPhase(peer, true)
        val shared = agreement.generateSecret()
        val prk = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(salt, "HmacSHA256"))
            doFinal(shared)
        }
        val info = ("ORION-SYNC-v1:" + sessionId).toByteArray(Charsets.UTF_8)
        val expand = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(prk, "HmacSHA256"))
            update(info)
            update(1.toByte())
            doFinal()
        }
        shared.fill(0)
        prk.fill(0)
        return expand.copyOf(32)
    }

    fun encryptSessionPayload(key: ByteArray, plaintext: ByteArray): ByteArray {
        require(key.size == 32 && plaintext.size <= 1_048_576)
        val nonce = ByteArray(12).also(java.security.SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD("ORION-SYNC-PAYLOAD-v1".toByteArray())
        return nonce + cipher.doFinal(plaintext)
    }

    fun decryptSessionPayload(key: ByteArray, envelope: ByteArray): ByteArray {
        require(key.size == 32 && envelope.size in 28..(1_048_576 + 28))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, envelope.copyOfRange(0, 12)))
        cipher.updateAAD("ORION-SYNC-PAYLOAD-v1".toByteArray())
        return cipher.doFinal(envelope.copyOfRange(12, envelope.size))
    }

    companion object {
        /** Rejects pairing unless the user explicitly approved the independently compared fingerprint. */
        fun parseApprovedPairingBundle(raw: String, expectedFingerprint: String, userApproved: Boolean): OrionSyncPeerIdentity {
            require(userApproved) { "Une approbation explicite du jumelage est obligatoire." }
            require(raw.length in 1..16_384 && expectedFingerprint.matches(Regex("[0-9a-fA-F]{64}")))
            val json = JSONObject(raw)
            require(json.optInt("version") == 1)
            val deviceId = json.getString("device_id")
            val displayName = json.getString("display_name")
            val keyId = json.getString("key_id")
            require(deviceId.matches(Regex("[A-Za-z0-9_.-]{1,128}")) && displayName.length in 1..120 && keyId.matches(Regex("[A-Za-z0-9_.-]{1,128}")))
            val signing = Base64.decode(json.getString("signing_public_key_base64"), Base64.DEFAULT)
            val agreement = Base64.decode(json.getString("agreement_public_key_base64"), Base64.DEFAULT)
            // Parse both public keys before trusting their fingerprints.
            val factory = KeyFactory.getInstance("EC")
            val signingKey = factory.generatePublic(X509EncodedKeySpec(signing))
            val agreementKey = factory.generatePublic(X509EncodedKeySpec(agreement))
            require(signingKey is ECPublicKey && agreementKey is ECPublicKey &&
                signingKey.params.order.bitLength() == 256 && agreementKey.params.order.bitLength() == 256)
            val fingerprint = MessageDigest.getInstance("SHA-256")
                .digest(signing + agreement).joinToString("") { "%02x".format(it.toInt() and 0xff) }
            require(fingerprint.equals(expectedFingerprint, ignoreCase = true) &&
                fingerprint.equals(json.getString("fingerprint_sha256"), ignoreCase = true)) {
                "L'empreinte de la clé distante ne correspond pas."
            }
            return OrionSyncPeerIdentity(deviceId, displayName, keyId, signing, agreement, fingerprint)
        }
    }

    private fun publicKey(alias: String): ByteArray {
        ensureKeys()
        return store.getCertificate(alias).publicKey.encoded
    }
}
