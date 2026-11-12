package com.orion.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Historique de conversation chiffré au repos avec AES-256-GCM.
 * La clé n'est jamais exportée et reste dans Android Keystore.
 */
object ConversationStore {
    private const val PREFS = "orion_settings"
    private const val ENCRYPTED = "conversation_encrypted"
    private const val LEGACY = "conversation_json"
    private const val ALIAS = "orion_conversation_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val MAX_TURNS = 60

    @Synchronized
    fun load(context: Context): List<OrionAiClient.Turn> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val packedText = prefs.getString(ENCRYPTED, null)
        if (!packedText.isNullOrBlank()) {
            val clear = runCatching { decrypt(packedText) }.getOrNull() ?: return emptyList()
            return parse(clear)
        }

        // Migration unique de l'historique prototype : chiffrement avant suppression du clair.
        val legacy = prefs.getString(LEGACY, null) ?: return emptyList()
        val migrated = parse(legacy)
        if (save(context, migrated)) {
            prefs.edit().remove(LEGACY).apply()
        }
        return migrated
    }

    @Synchronized
    fun save(context: Context, turns: List<OrionAiClient.Turn>): Boolean {
        return try {
            val array = JSONArray()
            turns.takeLast(MAX_TURNS).forEach { turn ->
                if (turn.role == "user" || turn.role == "assistant") {
                    array.put(JSONObject().put("role", turn.role).put("content", turn.content.take(8000)))
                }
            }
            val encrypted = encrypt(array.toString())
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(ENCRYPTED, encrypted)
                .remove(LEGACY)
                .commit()
        } catch (_: Exception) {
            false
        }
    }

    private fun parse(raw: String): List<OrionAiClient.Turn> = try {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val role = item.optString("role")
                val body = item.optString("content")
                if ((role == "user" || role == "assistant") && body.isNotBlank()) {
                    add(OrionAiClient.Turn(role, body.take(8000)))
                }
            }
        }.takeLast(MAX_TURNS)
    } catch (_: Exception) {
        emptyList()
    }

    private fun encrypt(clear: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val packed = cipher.iv + cipher.doFinal(clear.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    private fun decrypt(packedText: String): String {
        val packed = Base64.decode(packedText, Base64.NO_WRAP)
        require(packed.size > 12)
        val iv = packed.copyOfRange(0, 12)
        val encrypted = packed.copyOfRange(12, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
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
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
