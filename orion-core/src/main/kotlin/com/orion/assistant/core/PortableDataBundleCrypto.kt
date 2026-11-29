package com.orion.assistant.core

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Streaming AES-256-GCM envelope for portable ORION data payloads.
 *
 * Format: ASCII magic/version, 96-bit random nonce, ciphertext, 128-bit tag.
 * The caller-supplied context is authenticated as AAD and should bind the
 * ciphertext to its manifest path and bundle id. This class does not manage
 * keys; Android Keystore / desktop key stores must supply a non-exported key.
 *
 * IMPORTANT: decrypt() may write unauthenticated plaintext to its destination
 * before the final GCM tag is checked. That destination MUST be an isolated
 * temporary staging file/stream. Publish it only after decrypt() returns.
 * On any exception, discard the entire staged output.
 */
object PortableDataBundleCrypto {
    private val header = "ORION-ENC\n1\n".toByteArray(StandardCharsets.US_ASCII)
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val TAG_BYTES = TAG_BITS / 8
    private const val BUFFER_BYTES = 64 * 1024
    const val MAX_AAD_BYTES = 4096

    fun encrypt(
        input: InputStream,
        output: OutputStream,
        key: SecretKey,
        authenticatedContext: ByteArray,
        maxPlaintextBytes: Long,
        random: SecureRandom = SecureRandom()
    ): Long {
        validateArguments(key, authenticatedContext, maxPlaintextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(header)
        cipher.updateAAD(authenticatedContext)
        output.write(header)
        output.write(nonce)

        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val read = readProgress(input, buffer)
            if (read < 0) break
            if (total > maxPlaintextBytes - read.toLong()) {
                throw IllegalArgumentException("Plaintext exceeds the configured quota.")
            }
            total += read
            val encrypted = cipher.update(buffer, 0, read)
            if (encrypted != null && encrypted.isNotEmpty()) output.write(encrypted)
        }
        output.write(cipher.doFinal())
        output.flush()
        return total
    }

    /**
     * Decrypts into an isolated staging destination. The returned value is the
     * verified plaintext byte count; a bad tag throws and MUST trigger staging
     * deletion. Neither input nor output is closed by this method.
     */
    fun decrypt(
        input: InputStream,
        output: OutputStream,
        key: SecretKey,
        authenticatedContext: ByteArray,
        maxPlaintextBytes: Long
    ): Long {
        validateArguments(key, authenticatedContext, maxPlaintextBytes)
        val actualHeader = ByteArray(header.size)
        readFully(input, actualHeader)
        if (!actualHeader.contentEquals(header)) {
            throw IllegalArgumentException("Unsupported ORION encrypted payload format.")
        }
        val nonce = ByteArray(NONCE_BYTES)
        readFully(input, nonce)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(header)
        cipher.updateAAD(authenticatedContext)

        val buffer = ByteArray(BUFFER_BYTES)
        var encryptedBytes = 0L
        var plaintextBytes = 0L
        while (true) {
            val read = readProgress(input, buffer)
            if (read < 0) break
            if (encryptedBytes > maxPlaintextBytes + TAG_BYTES - read.toLong()) {
                throw IllegalArgumentException("Encrypted payload exceeds the configured quota.")
            }
            encryptedBytes += read
            val plaintext = cipher.update(buffer, 0, read)
            if (plaintext != null && plaintext.isNotEmpty()) {
                if (plaintextBytes > maxPlaintextBytes - plaintext.size.toLong()) {
                    throw IllegalArgumentException("Decrypted payload exceeds the configured quota.")
                }
                plaintextBytes += plaintext.size
                output.write(plaintext)
            }
        }
        if (encryptedBytes < TAG_BYTES) throw EOFException("Encrypted payload is missing its GCM tag.")
        val finalPlaintext = cipher.doFinal()
        if (plaintextBytes > maxPlaintextBytes - finalPlaintext.size.toLong()) {
            throw IllegalArgumentException("Decrypted payload exceeds the configured quota.")
        }
        plaintextBytes += finalPlaintext.size
        if (finalPlaintext.isNotEmpty()) output.write(finalPlaintext)
        output.flush()
        return plaintextBytes
    }

    private fun validateArguments(key: SecretKey, aad: ByteArray, maxBytes: Long) {
        require(key.algorithm.equals("AES", ignoreCase = true)) { "An AES key is required." }
        // Android Keystore keys are intentionally non-exportable (getEncoded() == null).
        // Their 256-bit size must be enforced by the platform key provisioner.
        val encoded = key.encoded
        require(encoded == null || encoded.size == 32) {
            "If the AES key is exportable, it must be exactly 256 bits."
        }
        require(aad.size <= MAX_AAD_BYTES) { "Authenticated context exceeds 4 KiB." }
        require(maxBytes >= 0L && maxBytes <= PortableDataPathPolicy.MAX_BUNDLE_BYTES) {
            "Invalid plaintext quota."
        }
    }

    /**
     * InputStream implementations should make progress for a non-empty buffer,
     * but defensive adapters may return zero. Force a one-byte read in that case
     * so a malformed stream cannot pin an import/export worker in a busy loop.
     */
    private fun readProgress(input: InputStream, buffer: ByteArray): Int {
        val read = input.read(buffer)
        if (read != 0) return read
        val single = input.read()
        if (single < 0) return -1
        buffer[0] = single.toByte()
        return 1
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read < 0) throw EOFException("Truncated ORION encrypted payload header.")
            if (read == 0) {
                val single = input.read()
                if (single < 0) throw EOFException("Truncated ORION encrypted payload header.")
                target[offset++] = single.toByte()
            } else {
                offset += read
            }
        }
    }
}
