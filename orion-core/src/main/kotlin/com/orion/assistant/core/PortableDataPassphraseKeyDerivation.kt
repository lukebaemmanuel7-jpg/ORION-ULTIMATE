package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Portable-backup key derivation for cross-device encrypted exports.
 *
 * Android Keystore keys are deliberately device-bound and non-exportable; they
 * cannot decrypt an archive on a replacement phone. Portable archives therefore
 * use a fresh random salt and a user-supplied passphrase-derived AES-256 key.
 * The passphrase is never persisted by this class.
 *
 * PBKDF2-HMAC-SHA-256 is implemented over explicit UTF-8 passphrase bytes so
 * Android/JVM providers cannot silently choose different character encodings.
 * The caller must store salt + iteration count in the authenticated archive
 * header and bind that header into payload AAD.
 */
object PortableDataPassphraseKeyDerivation {
    const val DEFAULT_ITERATIONS = 600_000
    const val MIN_ITERATIONS = 210_000
    const val MAX_ITERATIONS = 1_000_000
    const val SALT_BYTES = 16
    const val MAX_SALT_BYTES = 64
    const val KEY_BYTES = 32
    private const val HASH_BYTES = 32

    fun deriveAes256(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): SecretKey {
        require(passphrase.size in MIN_PASSPHRASE_CHARS..MAX_PASSPHRASE_CHARS) {
            "Portable backup passphrase must contain 12 to 1024 characters."
        }
        require(salt.size in SALT_BYTES..MAX_SALT_BYTES) {
            "PBKDF2 salt must contain 16 to 64 random bytes."
        }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) {
            "PBKDF2 iteration count is outside the accepted security policy."
        }

        val passwordBuffer = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(passphrase))
        val passwordBytes = ByteArray(passwordBuffer.remaining())
        passwordBuffer.get(passwordBytes)
        val blockInput = ByteBuffer.allocate(salt.size + 4)
        blockInput.put(salt)
        blockInput.putInt(1) // PBKDF2 block index, network byte order.
        val saltAndBlock = blockInput.array()
        val mac = Mac.getInstance("HmacSHA256")
        var u = ByteArray(0)
        val derived = ByteArray(HASH_BYTES)
        try {
            mac.init(SecretKeySpec(passwordBytes, "HmacSHA256"))
            u = mac.doFinal(saltAndBlock)
            u.copyInto(derived)
            repeat(iterations - 1) {
                val nextU = mac.doFinal(u)
                u.fill(0)
                u = nextU
                for (index in derived.indices) derived[index] =
                    (derived[index].toInt() xor u[index].toInt()).toByte()
            }
            return SecretKeySpec(derived, "AES")
        } finally {
            passwordBytes.fill(0)
            saltAndBlock.fill(0)
            u.fill(0)
            derived.fill(0)
            if (passwordBuffer.hasArray()) passwordBuffer.array().fill(0)
        }
    }

    private const val MIN_PASSPHRASE_CHARS = 12
    private const val MAX_PASSPHRASE_CHARS = 1024
}
