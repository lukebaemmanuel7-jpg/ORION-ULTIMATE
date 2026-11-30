package com.orion.assistant.core

import org.junit.Assert.assertFalse
import kotlin.test.assertFailsWith
import org.junit.Assert.assertTrue
import kotlin.test.Test
import java.security.MessageDigest

class PortableDataPassphraseKeyDerivationTest {
    @Test fun samePassphraseAndSaltDeriveSameAes256Key() {
        val passphrase = "correct horse battery staple".toCharArray()
        val salt = ByteArray(PortableDataPassphraseKeyDerivation.SALT_BYTES) { it.toByte() }
        val first = PortableDataPassphraseKeyDerivation.deriveAes256(passphrase, salt, 210_000)
        val second = PortableDataPassphraseKeyDerivation.deriveAes256(passphrase, salt, 210_000)
        assertEqualsBytes(first.encoded, second.encoded)
        assertTrue(first.encoded.size == 32)
    }

    @Test fun differentPassphraseOrSaltProducesDifferentKey() {
        val salt = ByteArray(16) { (it + 1).toByte() }
        val first = PortableDataPassphraseKeyDerivation.deriveAes256(
            "correct horse battery staple".toCharArray(), salt, 210_000
        ).encoded
        val otherPassphrase = PortableDataPassphraseKeyDerivation.deriveAes256(
            "another correct horse battery".toCharArray(), salt, 210_000
        ).encoded
        val otherSalt = PortableDataPassphraseKeyDerivation.deriveAes256(
            "correct horse battery staple".toCharArray(), ByteArray(16) { (it + 2).toByte() }, 210_000
        ).encoded
        assertFalse(MessageDigest.isEqual(first, otherPassphrase))
        assertFalse(MessageDigest.isEqual(first, otherSalt))
    }

    @Test fun rejectsWeakPassphraseSaltAndIterationCount() {
        assertFailsWith<IllegalArgumentException> {
            PortableDataPassphraseKeyDerivation.deriveAes256("short".toCharArray(), ByteArray(16), 210_000)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableDataPassphraseKeyDerivation.deriveAes256("long enough passphrase".toCharArray(), ByteArray(8), 210_000)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableDataPassphraseKeyDerivation.deriveAes256("long enough passphrase".toCharArray(), ByteArray(16), 10_000)
        }
    }

    private fun assertEqualsBytes(expected: ByteArray, actual: ByteArray) {
        assertTrue(MessageDigest.isEqual(expected, actual))
    }
    @Test fun matchesStandardPbkdf2HmacSha256ForAsciiPassphrases() {
        val passphrase = "correct horse battery staple".toCharArray()
        val salt = ByteArray(16) { (it * 7).toByte() }
        val iterations = 210_000
        val spec = javax.crypto.spec.PBEKeySpec(passphrase, salt, iterations, 256)
        val expected = try {
            javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        val actual = PortableDataPassphraseKeyDerivation.deriveAes256(
            passphrase, salt, iterations
        ).encoded
        assertTrue(MessageDigest.isEqual(expected, actual))
    }

}
