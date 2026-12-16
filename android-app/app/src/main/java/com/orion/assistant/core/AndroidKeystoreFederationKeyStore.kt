package com.orion.assistant.core

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement

/**
 * Android Keystore-backed P-256 identity and ECDH provider.
 *
 * Signing and key agreement use distinct non-exportable key pairs. Public keys
 * are X.509 SubjectPublicKeyInfo encodings. ECDSA signatures cross the ORION
 * protocol boundary as fixed-width 64-byte r||s values with low-S normalization.
 */
class AndroidKeystoreFederationKeyStore(context: Context) {
    private val appContext = context.applicationContext
    private val aliasNamespace = appContext.packageName
    private val federationGate = AndroidOrionFederationGate(appContext)

    fun createOrLoadIdentity(deviceId: String, displayName: String): OrionFederatedDevice =
        synchronized(OrionFederationProcessLock.LOCK) {
            federationGate.requireOpen()
            requireEcdhSupported()
            validateDeviceId(deviceId)
            require(displayName.length in 1..80 && displayName.none { it.code < 0x20 || it.code == 0x7f })
            val signingAlias = alias(deviceId, "sign")
            val agreementAlias = alias(deviceId, "ecdh")
            val store = keyStore()
            val signingExists = store.containsAlias(signingAlias)
            val agreementExists = store.containsAlias(agreementAlias)
            require(signingExists == agreementExists) {
                "Identité Android Keystore partielle; aucun remplacement automatique des clés."
            }
            val signing = if (signingExists) loadExistingKeyPair(signingAlias)
                else loadOrCreateKeyPair(signingAlias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            val agreement = if (agreementExists) loadExistingKeyPair(agreementAlias)
                else loadOrCreateKeyPair(agreementAlias, KeyProperties.PURPOSE_AGREE_KEY)
            val signingBytes = signing.public.encoded
            val agreementBytes = agreement.public.encoded
            OrionFederatedDevice(
                deviceId = deviceId,
                displayName = displayName,
                signingKeyId = sha256(signingBytes),
                signingPublicKey = signingBytes,
                protocolVersion = 2,
                keyAgreementPublicKey = agreementBytes
            ).also { require(it.isValid()) { "Identité Android Keystore invalide." } }
        }

    fun loadIdentity(deviceId: String, displayName: String): OrionFederatedDevice {
        return synchronized(OrionFederationProcessLock.LOCK) {
            federationGate.requireOpen()
            requireEcdhSupported()
            validateDeviceId(deviceId)
            require(displayName.length in 1..80 && displayName.none { it.code < 0x20 || it.code == 0x7f })
            val signing = loadExistingKeyPair(alias(deviceId, "sign"))
            val agreement = loadExistingKeyPair(alias(deviceId, "ecdh"))
            val signingBytes = signing.public.encoded
            OrionFederatedDevice(
                deviceId = deviceId,
                displayName = displayName,
                signingKeyId = sha256(signingBytes),
                signingPublicKey = signingBytes,
                protocolVersion = 2,
                keyAgreementPublicKey = agreement.public.encoded
            ).also { require(it.isValid()) { "Identité Android Keystore invalide." } }
        }
    }

    fun sign(deviceId: String, message: ByteArray): ByteArray {
        return synchronized(OrionFederationProcessLock.LOCK) {
            federationGate.requireOpen()
            validateDeviceId(deviceId)
            require(message.isNotEmpty() && message.size <= MAX_SIGNED_BYTES)
            val privateKey = loadExistingPrivateKey(alias(deviceId, "sign"))
            val signer = Signature.getInstance("SHA256withECDSA")
            signer.initSign(privateKey)
            signer.update(message)
            derToCanonicalRaw(signer.sign())
        }
    }

    fun signatureVerifier(): OrionSignatureVerifier = OrionSignatureVerifier { device, message, signature ->
        verify(device, message, signature)
    }

    fun verify(device: OrionFederatedDevice, message: ByteArray, rawSignature: ByteArray): Boolean {
        if (!device.isValid() || message.isEmpty() || message.size > MAX_SIGNED_BYTES) return false
        return try {
            val publicKey = KeyFactory.getInstance("EC").generatePublic(
                X509EncodedKeySpec(device.signingPublicKey)
            )
            requireP256(publicKey)
            val der = canonicalRawToDer(rawSignature)
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(message)
            verifier.verify(der)
        } catch (_: Exception) {
            false
        }
    }

    fun keyAgreementPublicKey(deviceId: String): ByteArray =
        synchronized(OrionFederationProcessLock.LOCK) {
            federationGate.requireOpen()
            requireEcdhSupported()
            validateDeviceId(deviceId)
            loadExistingKeyPair(alias(deviceId, "ecdh")).public.encoded.copyOf()
        }

    /** Idempotent, narrowly scoped primitive for a journaled identity-retirement transaction. */
    internal fun deleteIdentityKeyMaterial(deviceId: String): Boolean =
        synchronized(OrionFederationProcessLock.LOCK) {
            requireEcdhSupported()
            validateDeviceId(deviceId)
            val store = keyStore()
            val signingAlias = alias(deviceId, "sign")
            val agreementAlias = alias(deviceId, "ecdh")
            runCatching {
                if (store.containsAlias(signingAlias)) store.deleteEntry(signingAlias)
                if (store.containsAlias(agreementAlias)) store.deleteEntry(agreementAlias)
                !store.containsAlias(signingAlias) && !store.containsAlias(agreementAlias)
            }.getOrDefault(false)
        }


    internal fun hasIdentityKeyMaterial(deviceId: String): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        validateDeviceId(deviceId)
        val store = keyStore()
        store.containsAlias(alias(deviceId, "sign")) ||
            store.containsAlias(alias(deviceId, "ecdh"))
    }

    fun deriveSharedSecret(deviceId: String, peerPublicKeyX509: ByteArray): ByteArray {
        return synchronized(OrionFederationProcessLock.LOCK) {
            federationGate.requireOpen()
            requireEcdhSupported()
            validateDeviceId(deviceId)
            require(peerPublicKeyX509.size in 80..256)
            val peer = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerPublicKeyX509))
            requireP256(peer)
            val privateKey = loadExistingPrivateKey(alias(deviceId, "ecdh"))
            val agreement = KeyAgreement.getInstance("ECDH")
            agreement.init(privateKey)
            agreement.doPhase(peer, true)
            agreement.generateSecret().also {
                require(it.size == 32) { "Secret ECDH P-256 inattendu." }
            }
        }
    }

    fun deriveSyncKey(
        localDevice: OrionFederatedDevice,
        peerDevice: OrionFederatedDevice,
        senderDeviceId: String,
        recipientDeviceId: String,
        keyVersion: Int
    ): ByteArray {
        return synchronized(OrionFederationProcessLock.LOCK) {
            federationGate.requireOpen()
            require(localDevice.isValid() && peerDevice.isValid())
            require(localDevice.protocolVersion == 2 && peerDevice.protocolVersion == 2)
            require(localDevice.keyAgreementPublicKey.contentEquals(
                loadExistingKeyPair(alias(localDevice.deviceId, "ecdh")).public.encoded
            )) {
                "La clé ECDH locale ne correspond pas à l'identité annoncée."
            }
            require(
                (senderDeviceId == localDevice.deviceId && recipientDeviceId == peerDevice.deviceId) ||
                    (senderDeviceId == peerDevice.deviceId && recipientDeviceId == localDevice.deviceId)
            )
            val sharedSecret = deriveSharedSecret(localDevice.deviceId, peerDevice.keyAgreementPublicKey)
            try {
                OrionSyncKeySchedule.derivePairwiseKey(
                    sharedSecret = sharedSecret,
                    localDeviceId = localDevice.deviceId,
                    peerDeviceId = peerDevice.deviceId,
                    localSigningKeyId = localDevice.signingKeyId,
                    peerSigningKeyId = peerDevice.signingKeyId,
                    senderDeviceId = senderDeviceId,
                    recipientDeviceId = recipientDeviceId,
                    keyVersion = keyVersion
                )
            } finally {
                sharedSecret.fill(0)
            }
        }
    }

    fun signingKeyHardwareBacked(deviceId: String): Boolean =
        synchronized(OrionFederationProcessLock.LOCK) {
            federationGate.requireOpen()
            isHardwareBacked(loadExistingPrivateKey(alias(deviceId, "sign")))
        }

    fun agreementKeyHardwareBacked(deviceId: String): Boolean =
        synchronized(OrionFederationProcessLock.LOCK) {
            federationGate.requireOpen()
            isHardwareBacked(loadExistingPrivateKey(alias(deviceId, "ecdh")))
        }

    private fun isHardwareBacked(privateKey: PrivateKey): Boolean {
        val factory = KeyFactory.getInstance(privateKey.algorithm, ANDROID_KEYSTORE)
        val info = factory.getKeySpec(privateKey, KeyInfo::class.java)
        return info.isInsideSecureHardware
    }

    private fun loadOrCreateKeyPair(alias: String, purposes: Int): KeyPair {
        val store = keyStore()
        if (store.containsAlias(alias)) return loadExistingKeyPair(alias)
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(alias, purposes)
            .setAlgorithmParameterSpec(ECGenParameterSpec(CURVE))
        if ((purposes and KeyProperties.PURPOSE_SIGN) != 0) {
            builder.setDigests(KeyProperties.DIGEST_SHA256)
        }
        generator.initialize(builder.build())
        return generator.generateKeyPair()
    }

    private fun loadExistingKeyPair(alias: String): KeyPair {
        val store = keyStore()
        require(store.containsAlias(alias)) { "Paire de clés Keystore absente : $alias" }
        val privateKey = store.getKey(alias, null) as? PrivateKey
            ?: throw IllegalStateException("Clé privée Keystore absente pour un alias existant.")
        val certificate = store.getCertificate(alias)
            ?: throw IllegalStateException("Certificat Keystore absent pour un alias existant.")
        val publicKey = certificate.publicKey
        requireP256(publicKey)
        return KeyPair(publicKey, privateKey)
    }

    private fun loadExistingPrivateKey(alias: String): PrivateKey {
        val store = keyStore()
        require(store.containsAlias(alias)) { "Clé Keystore non initialisée : $alias" }
        return store.getKey(alias, null) as? PrivateKey
            ?: throw IllegalStateException("Clé privée Keystore indisponible : $alias")
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun alias(deviceId: String, purpose: String): String =
        "$aliasNamespace.orion.federation.$purpose.v2.${sha256(deviceId.toByteArray()).take(32)}"

    private fun requireEcdhSupported() {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "ECDH Android Keystore exige Android 12 ou ultérieur."
        }
    }

    private fun validateDeviceId(deviceId: String) {
        require(DEVICE_ID.matches(deviceId)) { "Identifiant d'appareil invalide." }
    }

    private fun requireP256(key: java.security.PublicKey) {
        val ec = key as? java.security.interfaces.ECPublicKey
            ?: throw IllegalArgumentException("Clé EC obligatoire.")
        require(ec.params.order == P256_ORDER && ec.params.curve.field.fieldSize == 256) {
            "Seules les clés secp256r1/P-256 sont acceptées."
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun derToCanonicalRaw(der: ByteArray): ByteArray {
        var offset = 0
        require(der.size >= 8 && der[offset++].toInt() == 0x30)
        val sequenceLength = readDerLength(der, offset).also { offset = it.second }.first
        require(sequenceLength == der.size - offset)
        fun readInteger(): BigInteger {
            require(der[offset++].toInt() == 0x02)
            val parsed = readDerLength(der, offset)
            val length = parsed.first
            offset = parsed.second
            require(length in 1..33 && offset + length <= der.size)
            val value = BigInteger(1, der.copyOfRange(offset, offset + length))
            offset += length
            require(value.signum() > 0 && value < P256_ORDER)
            return value
        }
        val r = readInteger()
        var s = readInteger()
        require(offset == der.size)
        if (s > P256_HALF_ORDER) s = P256_ORDER.subtract(s)
        return fixed32(r) + fixed32(s)
    }

    private fun canonicalRawToDer(raw: ByteArray): ByteArray {
        require(raw.size == 64)
        val r = BigInteger(1, raw.copyOfRange(0, 32))
        val s = BigInteger(1, raw.copyOfRange(32, 64))
        require(r.signum() > 0 && r < P256_ORDER && s.signum() > 0 && s <= P256_HALF_ORDER)
        val rBytes = derInteger(r)
        val sBytes = derInteger(s)
        val body = rBytes + sBytes
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    private fun derInteger(value: BigInteger): ByteArray {
        var bytes = value.toByteArray()
        if (bytes.size > 1 && bytes[0] == 0.toByte() && bytes[1] >= 0) bytes = bytes.copyOfRange(1, bytes.size)
        return byteArrayOf(0x02, bytes.size.toByte()) + bytes
    }

    private fun readDerLength(bytes: ByteArray, start: Int): Pair<Int, Int> {
        require(start < bytes.size)
        val first = bytes[start].toInt() and 0xff
        if (first < 0x80) return first to (start + 1)
        val count = first and 0x7f
        require(count in 1..2 && start + 1 + count <= bytes.size)
        var length = 0
        repeat(count) { length = (length shl 8) or (bytes[start + 1 + it].toInt() and 0xff) }
        require(length >= 0x80)
        return length to (start + 1 + count)
    }

    private fun fixed32(value: BigInteger): ByteArray {
        val bytes = value.toByteArray().let {
            if (it.size == 33 && it[0] == 0.toByte()) it.copyOfRange(1, 33) else it
        }
        require(bytes.size <= 32)
        return ByteArray(32 - bytes.size) + bytes
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val CURVE = "secp256r1"
        private const val MAX_SIGNED_BYTES = 6 * 1024 * 1024
        private val DEVICE_ID = Regex("[A-Za-z0-9._-]{8,80}")
        private val P256_ORDER = BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)
        private val P256_HALF_ORDER = P256_ORDER.shiftRight(1)
    }
}
