package com.orion.assistant.core

import java.io.ByteArrayOutputStream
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
 * Routing/session metadata is visible but authenticated as GCM associated data.
 *
 * Keys are injected by a protected peer-scoped resolver and must be distinct from
 * signing keys and bridge credentials. The resolver transfers ownership of a fresh,
 * disposable 32-byte array; this cipher zeroes that array and its working copy.
 * The caller verifies the inner signature and applies durable replay protection
 * after decrypting.
 */
class OrionSyncWireCipher(
    private val activeKeyVersion: (peerDeviceId: String) -> Int,
    private val keyResolver: (peerDeviceId: String, version: Int, senderDeviceId: String, recipientDeviceId: String) -> ByteArray,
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
        require(plaintext.size in 1..(MAX_ENVELOPE_BYTES - 256))
        val version = activeKeyVersion(recipientDeviceId)
        val key = resolveKey(recipientDeviceId, version, senderDeviceId, recipientDeviceId)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = buildHeader(senderDeviceId, recipientDeviceId, sessionId, sequence, version, nonce)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(header)
            val ciphertext = cipher.doFinal(plaintext)
            return (header + ciphertext).also { require(it.size <= MAX_ENVELOPE_BYTES) }
        } finally {
            key.fill(0)
        }
    }

    fun decrypt(
        envelope: ByteArray,
        expectedSenderDeviceId: String,
        expectedRecipientDeviceId: String,
        expectedSessionId: String,
        expectedSequence: Long
    ): ByteArray {
        validateContext(expectedSenderDeviceId, expectedRecipientDeviceId, expectedSessionId, expectedSequence)
        require(envelope.size in MIN_ENVELOPE_BYTES..MAX_ENVELOPE_BYTES)
        val input = ByteBuffer.wrap(envelope).order(ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(MAGIC.size).also(input::get)
        require(magic.contentEquals(MAGIC) && input.get() == VERSION)
        val version = input.int
        require(version > 0)
        val sender = input.readAsciiField(80)
        val recipient = input.readAsciiField(80)
        val session = input.readAsciiField(64)
        val sequence = input.long
        require(
            sender == expectedSenderDeviceId &&
                recipient == expectedRecipientDeviceId &&
                session == expectedSessionId &&
                sequence == expectedSequence
        ) { "Contexte de pair, session ou séquence inattendu." }
        val nonce = ByteArray(NONCE_BYTES).also(input::get)
        val headerSize = input.position()
        val header = envelope.copyOfRange(0, headerSize)
        val ciphertext = ByteArray(input.remaining()).also(input::get)
        val key = resolveKey(expectedSenderDeviceId, version, expectedSenderDeviceId, expectedRecipientDeviceId)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(header)
            return try {
                cipher.doFinal(ciphertext)
            } catch (failure: AEADBadTagException) {
                throw SecurityException("Authentification AEAD échouée : clé ou métadonnées incorrectes.", failure)
            }
        } finally {
            key.fill(0)
        }
    }

    private fun resolveKey(peer: String, version: Int, sender: String, recipient: String): ByteArray {
        require(DEVICE.matches(peer) && version > 0)
        val resolved = keyResolver(peer, version, sender, recipient)
        try {
            require(resolved.size == KEY_BYTES) { "Un résolveur protégé doit fournir une clé AES-256." }
            return resolved.copyOf()
        } finally {
            // The resolver transfers ownership of this ephemeral key material.
            resolved.fill(0)
        }
    }

    private fun validateContext(sender: String, recipient: String, session: String, sequence: Long) {
        require(DEVICE.matches(sender) && DEVICE.matches(recipient) && sender != recipient)
        require(SESSION.matches(session) && sequence >= 0)
    }

    private fun buildHeader(
        sender: String, recipient: String, session: String, sequence: Long,
        version: Int, nonce: ByteArray
    ): ByteArray {
        require(version > 0 && nonce.size == NONCE_BYTES)
        val output = ByteArrayOutputStream()
        output.write(MAGIC)
        output.write(VERSION.toInt())
        output.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(version).array())
        output.writeAsciiField(sender)
        output.writeAsciiField(recipient)
        output.writeAsciiField(session)
        output.write(ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(sequence).array())
        output.write(nonce)
        return output.toByteArray()
    }

    private fun ByteArrayOutputStream.writeAsciiField(value: String) {
        val bytes = value.toByteArray(StandardCharsets.US_ASCII)
        require(bytes.size in 1..80)
        write(ByteBuffer.allocate(2).order(ByteOrder.BIG_ENDIAN).putShort(bytes.size.toShort()).array())
        write(bytes)
    }

    private fun ByteBuffer.readAsciiField(maxBytes: Int): String {
        require(remaining() >= 2)
        val size = short.toInt() and 0xffff
        require(size in 1..maxBytes && remaining() >= size)
        val bytes = ByteArray(size).also(::get)
        val value = String(bytes, StandardCharsets.US_ASCII)
        require(value.toByteArray(StandardCharsets.US_ASCII).contentEquals(bytes))
        return value
    }

    companion object {
        private val MAGIC = "ORION-SYNC-AEAD".toByteArray(StandardCharsets.US_ASCII)
        private const val VERSION: Byte = 1
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val KEY_BYTES = 32
        const val MAX_ENVELOPE_BYTES = 6 * 1024 * 1024
        private const val MIN_ENVELOPE_BYTES = 15 + 1 + 4 + (2 + 8) + (2 + 8) + (2 + 16) + 8 + 12 + 16
        private val DEVICE = Regex("[A-Za-z0-9._-]{8,80}")
        private val SESSION = Regex("[A-Za-z0-9-]{16,64}")
    }
}
