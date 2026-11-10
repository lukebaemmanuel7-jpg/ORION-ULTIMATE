package com.orion.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores provider credentials encrypted with an AES-256 key held by Android Keystore.
 * The raw API key is never written to ordinary SharedPreferences.
 */
object SecretStore {
    private const val PREFS = "orion_settings"
    private const val VALUE = "ai_key_encrypted"
    private const val LEGACY = "ai_key"
    private const val ALIAS = "orion_api_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun put(context: Context, value: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (value.isBlank()) {
            prefs.edit().remove(VALUE).remove(LEGACY).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        prefs.edit().putString(VALUE, Base64.encodeToString(packed, Base64.NO_WRAP))
            .remove(LEGACY).apply()
    }

    fun get(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val packedText = prefs.getString(VALUE, null)
        if (packedText.isNullOrBlank()) {
            // One-time migration from the prototype's plaintext preference.
            val legacy = prefs.getString(LEGACY, null).orEmpty()
            if (legacy.isNotBlank()) {
                return try {
                    put(context, legacy)
                    legacy
                } catch (_: Exception) {
                    // Keep the legacy value untouched if Keystore migration is unavailable.
                    ""
                }
            }
            return ""
        }
        return try {
            val packed = Base64.decode(packedText, Base64.NO_WRAP)
            require(packed.size > 12)
            val iv = packed.copyOfRange(0, 12)
            val encrypted = packed.copyOfRange(12, packed.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
