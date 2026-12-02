package com.orion.assistant.core

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Portable authenticated encryption for ORION DATA backups.
 *
 * The passphrase-derived key is deliberately not stored on the device, so an
 * encrypted backup can be restored on another platform/device. Callers must
 * clear their passphrase CharArray after use. The format is versioned and
 * authenticates its complete header as AES-GCM additional data.
 */
class OrionDataBackupCipher(
    private val random: SecureRandom = SecureRandom()
) {
    fun encrypt(plain: ByteArray, passphrase: CharArray): ByteArray {
        require(plain.size <= MAX_PLAINTEXT_BYTES) { "Backup exceeds the maximum size." }
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) { "Passphrase is too short." }

        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .put(MAGIC)
            .put(FORMAT_VERSION)
            .putInt(PBKDF2_ITERATIONS)
            .put(salt)
            .put(nonce)
            .array()

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            deriveKey(passphrase, salt),
            GCMParameterSpec(GCM_TAG_BITS, nonce)
        )
        cipher.updateAAD(header)
        val encrypted = cipher.doFinal(plain)
        return ByteArrayOutputStream(header.size + encrypted.size).apply {
            write(header)
            write(encrypted)
        }.toByteArray()
    }

    /**
     * Streaming ORIONBK2 encryption. The caller owns both streams; this method
     * writes the authenticated header followed by AES-GCM ciphertext and tag.
     */
    fun encrypt(input: InputStream, output: OutputStream, passphrase: CharArray) {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) { "Passphrase is too short." }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .put(STREAM_MAGIC).put(STREAM_FORMAT_VERSION)
            .putInt(PBKDF2_ITERATIONS).put(salt).put(nonce).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(header)
        output.write(header)
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            total += count
            require(total <= MAX_STREAM_PLAINTEXT_BYTES) { "Backup exceeds streaming size limit." }
            val encrypted = cipher.update(buffer, 0, count)
            if (encrypted != null && encrypted.isNotEmpty()) output.write(encrypted)
        }
        val finalBytes = cipher.doFinal()
        if (finalBytes.isNotEmpty()) output.write(finalBytes)
        output.flush()
    }

    /**
     * Streaming authenticated decryption. Plaintext may be written to the
     * supplied temporary output before GCM finalization; callers MUST keep it
     * unpublished and delete it if this method throws.
     */
    fun decrypt(input: InputStream, output: OutputStream, passphrase: CharArray) {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) { "Passphrase is too short." }
        val header = ByteArray(HEADER_BYTES)
        readFully(input, header)
        val buffer = ByteBuffer.wrap(header)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        require(magic.contentEquals(STREAM_MAGIC) || magic.contentEquals(MAGIC)) {
            "Unknown ORION backup format."
        }
        val version = buffer.get()
        require(
            (magic.contentEquals(STREAM_MAGIC) && version == STREAM_FORMAT_VERSION) ||
                (magic.contentEquals(MAGIC) && version == FORMAT_VERSION)
        ) { "Unsupported ORION backup version." }
        val iterations = buffer.int
        require(iterations == PBKDF2_ITERATIONS) { "Unsupported key derivation parameters." }
        val salt = ByteArray(SALT_BYTES).also(buffer::get)
        val nonce = ByteArray(NONCE_BYTES).also(buffer::get)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(header)
        val chunk = ByteArray(STREAM_BUFFER_BYTES)
        var encryptedBytes = 0L
        var plainBytes = 0L
        try {
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                if (count == 0) continue
                encryptedBytes += count
                require(encryptedBytes <= MAX_STREAM_ENVELOPE_BYTES) { "Backup exceeds streaming size limit." }
                val plain = cipher.update(chunk, 0, count)
                if (plain != null && plain.isNotEmpty()) {
                    plainBytes += plain.size
                    require(plainBytes <= MAX_STREAM_PLAINTEXT_BYTES) { "Decrypted backup exceeds streaming size limit." }
                    output.write(plain)
                }
            }
            val finalBytes = cipher.doFinal()
            plainBytes += finalBytes.size
            require(plainBytes <= MAX_STREAM_PLAINTEXT_BYTES) { "Decrypted backup exceeds streaming size limit." }
            if (finalBytes.isNotEmpty()) output.write(finalBytes)
            output.flush()
        } catch (failure: Exception) {
            throw SecurityException("Backup authentication or streaming validation failed.", failure)
        }
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = input.read(target, offset, target.size - offset)
            if (count < 0) throw IllegalArgumentException("Backup envelope is truncated.")
            if (count > 0) offset += count
        }
    }

    fun decrypt(envelope: ByteArray, passphrase: CharArray): ByteArray {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) { "Passphrase is too short." }
        require(envelope.size >= HEADER_BYTES + GCM_TAG_BYTES) { "Backup envelope is truncated." }
        require(envelope.size <= MAX_ENVELOPE_BYTES) { "Backup envelope exceeds the maximum size." }

        val buffer = ByteBuffer.wrap(envelope)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        require(magic.contentEquals(MAGIC)) { "Unknown ORION backup format." }
        val version = buffer.get()
        require(version == FORMAT_VERSION) { "Unsupported ORION backup version." }
        val iterations = buffer.int
        require(iterations == PBKDF2_ITERATIONS) { "Unsupported key derivation parameters." }
        val salt = ByteArray(SALT_BYTES).also(buffer::get)
        val nonce = ByteArray(NONCE_BYTES).also(buffer::get)
        val header = envelope.copyOfRange(0, HEADER_BYTES)
        val ciphertext = envelope.copyOfRange(HEADER_BYTES, envelope.size)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            deriveKey(passphrase, salt),
            GCMParameterSpec(GCM_TAG_BITS, nonce)
        )
        cipher.updateAAD(header)
        return try {
            cipher.doFinal(ciphertext).also {
                require(it.size <= MAX_PLAINTEXT_BYTES) { "Decrypted backup exceeds the maximum size." }
            }
        } catch (failure: Exception) {
            throw SecurityException("Backup authentication failed: wrong passphrase or modified data.", failure)
        }
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, KEY_BITS)
        return try {
            val encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
            SecretKeySpec(encoded, "AES").also { encoded.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private val MAGIC = "ORIONBK1".toByteArray(StandardCharsets.US_ASCII)
        private val STREAM_MAGIC = "ORIONBK2".toByteArray(StandardCharsets.US_ASCII)
        private const val FORMAT_VERSION: Byte = 1
        private const val STREAM_FORMAT_VERSION: Byte = 2
        private const val PBKDF2_ITERATIONS = 210_000
        private const val KEY_BITS = 256
        private const val SALT_BYTES = 16
        private const val NONCE_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
        private const val HEADER_BYTES = 8 + 1 + 4 + SALT_BYTES + NONCE_BYTES
        private const val MIN_PASSPHRASE_LENGTH = 12
        const val MAX_PLAINTEXT_BYTES = 64 * 1024 * 1024
        private const val STREAM_BUFFER_BYTES = 32 * 1024
        const val MAX_STREAM_PLAINTEXT_BYTES = 8L * 1024 * 1024 * 1024
        private const val MAX_STREAM_ENVELOPE_BYTES = MAX_STREAM_PLAINTEXT_BYTES + 1024 * 1024
        private const val MAX_ENVELOPE_BYTES = MAX_PLAINTEXT_BYTES + HEADER_BYTES + GCM_TAG_BYTES
    }
}
