package com.orion.assistant

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.orion.assistant.core.OrionDataCipher
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM envelope for ORION memory, knowledge and conversation journals.
 * The key is installation-bound; portable migration must use the passphrase backup.
 */
class AndroidKeystoreOrionDataCipher : OrionDataCipher {
    private val random = SecureRandom()

    override fun encrypt(plain: ByteArray): ByteArray = encrypt(plain, "")

    override fun encrypt(plain: ByteArray, context: String): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad(V2_MAGIC, context))
        val sealed = cipher.doFinal(plain)
        return ByteBuffer.allocate(V2_MAGIC.size + nonce.size + sealed.size)
            .put(V2_MAGIC).put(nonce).put(sealed).array()
    }

    override fun decrypt(encrypted: ByteArray): ByteArray = decrypt(encrypted, "")

    override fun decrypt(encrypted: ByteArray, context: String): ByteArray {
        require(encrypted.size >= V1_MAGIC.size + NONCE_BYTES + TAG_BYTES) {
            "Encrypted ORION DATA file is truncated."
        }
        val buffer = ByteBuffer.wrap(encrypted)
        val magic = ByteArray(V1_MAGIC.size).also(buffer::get)
        val aad = when {
            magic.contentEquals(V1_MAGIC) -> V1_MAGIC // Backward-compatible v1 envelope.
            magic.contentEquals(V2_MAGIC) -> aad(V2_MAGIC, context)
            else -> throw IllegalArgumentException("Unknown encrypted ORION DATA format.")
        }
        val nonce = ByteArray(NONCE_BYTES).also(buffer::get)
        val sealed = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(sealed)
    }

    private fun aad(magic: ByteArray, context: String): ByteArray {
        val contextBytes = context.toByteArray(StandardCharsets.UTF_8)
        return ByteBuffer.allocate(magic.size + 4 + contextBytes.size)
            .put(magic).putInt(contextBytes.size).put(contextBytes).array()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "orion.data.all.aes256.v1"
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
        const val TAG_BYTES = TAG_BITS / 8
        val V1_MAGIC = "ORIONDATA1".toByteArray(StandardCharsets.US_ASCII)
        val V2_MAGIC = "ORIONDATA2".toByteArray(StandardCharsets.US_ASCII)
    }
}
