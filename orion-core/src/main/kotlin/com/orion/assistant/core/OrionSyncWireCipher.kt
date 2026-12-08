package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cross-platform AES-256-GCM envelope matching termux-runtime/orion_sync_wire_aead.py.
 *
 * Key material is injected by the host and must be peer-scoped, versioned, protected,
 * and distinct from signing keys and bridge Bearer credentials. This class never
 * creates or persists keys. The caller must verify the inner Ed25519 signature
 * after decryption and apply replay protection before accepting the message.
 */
class OrionSyncWireCipher(
    private val activeKeyVersion: (peerDeviceId: String) -> Int,
    private val keyResolver: (peerDeviceId: String, version: Int) -> ByteArray,
    private val random: SecureRandom = SecureRandom()
) {
    fun encrypt(
        plaintext: ByteArray,
        senderDeviceId: String,
        recipientDeviceId: String,
        sessionId: String,
        sequence: Long
    ): ByteArray {
        validateContext(senderDeviceId, recipientDeviceId, sessionId, sequence)
        require(plaintext.size in 1..(MAX_ENVELOPE_BYTES - 64))
        val version = activeKeyVersion(recipientDeviceId)
        val key = resolveKey(recipientDeviceId, version)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(associatedData(senderDeviceId, recipientDeviceId, sessionId, sequence, version))
        val ciphertext = cipher.doFinal(plaintext)
        return ByteBuffer.allocate(MAGIC.size + 1 + 4 + NONCE_BYTES + ciphertext.size)
            .order(ByteOrder.BIG_ENDIAN)
            .put(MAGIC).put(VERSION).putInt(version).put(nonce).put(ciphertext).array()
            .also { require(it.size <= MAX_ENVELOPE_BYTES) }
    }

    fun decrypt(
        envelope: ByteArray,
        senderDeviceId: String,
        recipientDeviceId: String,
        sessionId: String,
        sequence: Long
    ): ByteArray {
        validateContext(senderDeviceId, recipientDeviceId, sessionId, sequence)
        require(envelope.size in MIN_ENVELOPE_BYTES..MAX_ENVELOPE_BYTES)
        val buffer = ByteBuffer.wrap(envelope).order(ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        require(magic.contentEquals(MAGIC) && buffer.get() == VERSION)
        val version = buffer.int
        require(version > 0)
        val nonce = ByteArray(NONCE_BYTES).also(buffer::get)
        val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
        val key = resolveKey(senderDeviceId, version)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(associatedData(senderDeviceId, recipientDeviceId, sessionId, sequence, version))
        return try {
            cipher.doFinal(ciphertext)
        } catch (failure: AEADBadTagException) {
            throw SecurityException("Authentification AEAD échouée : clé, pair ou contexte incorrect.", failure)
        }
    }

    private fun resolveKey(peer: String, version: Int): ByteArray {
        require(version > 0)
        val key = keyResolver(peer, version)
        require(key.size == KEY_BYTES) { "Un résolveur protégé doit fournir une clé AES-256." }
        return key.copyOf()
    }

    private fun validateContext(sender: String, recipient: String, session: String, sequence: Long) {
        require(DEVICE.matches(sender) && DEVICE.matches(recipient) && sender != recipient)
        require(SESSION.matches(session) && sequence >= 0)
    }

    private fun associatedData(
        sender: String, recipient: String, session: String, sequence: Long, version: Int
    ): ByteArray = listOf(
        "ORION-SYNC-AEAD-V1", sender, recipient, session, sequence.toString(), version.toString()
    ).joinToString("\n").toByteArray(StandardCharsets.US_ASCII)

    companion object {
        private val MAGIC = "ORION-SYNC-AEAD".toByteArray(StandardCharsets.US_ASCII)
        private const val VERSION: Byte = 1
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val KEY_BYTES = 32
        const val MAX_ENVELOPE_BYTES = 6 * 1024 * 1024
        private const val MIN_ENVELOPE_BYTES = 15 + 1 + 4 + NONCE_BYTES + 16 + 1
        private val DEVICE = Regex("[A-Za-z0-9._-]{8,80}")
        private val SESSION = Regex("[A-Za-z0-9-]{16,64}")
    }
}
