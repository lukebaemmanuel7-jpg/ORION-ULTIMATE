package com.orion.assistant.core

import java.security.spec.KeySpec
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Portable-backup key derivation for cross-device encrypted exports.
 *
 * Android Keystore keys are deliberately device-bound and non-exportable; they
 * cannot decrypt an archive on a replacement phone. Portable archives therefore
 * use a fresh random salt and a user-supplied passphrase-derived AES-256 key.
 * The passphrase is never persisted by this class.
 *
 * This is separate from the device-local Keystore key path. The caller must store
 * salt + iteration count in the authenticated archive header and bind that header
 * into the payload AAD. Never reuse one salt/passphrase pair as a general-purpose
 * key-management substitute.
 */
object PortableDataPassphraseKeyDerivation {
    const val DEFAULT_ITERATIONS = 600_000
    const val MIN_ITERATIONS = 210_000
    const val MAX_ITERATIONS = 1_000_000
    const val SALT_BYTES = 16
    const val MAX_SALT_BYTES = 64
    const val KEY_BYTES = 32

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
        val spec = PBEKeySpec(passphrase, salt.copyOf(), iterations, KEY_BYTES * 8)
        return try {
            val encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
            try {
                require(encoded.size == KEY_BYTES) { "PBKDF2 did not return a 256-bit key." }
                SecretKeySpec(encoded, "AES")
            } finally {
                encoded.fill(0)
            }
        } finally {
            spec.clearPassword()
        }
    }

    private const val MIN_PASSPHRASE_CHARS = 12
    private const val MAX_PASSPHRASE_CHARS = 1024
}
