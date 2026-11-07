package com.orion.assistant

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Souvenirs explicites chiffrés AES-256-GCM dans une base privée Android. */
class PersonalMemoryStore(context: Context) : SQLiteOpenHelper(
    context.applicationContext, "orion_personal_memory.db", null, 1
) {
    companion object { private const val KEY_ALIAS = "orion_personal_memory_aes_v1" }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE memories (id INTEGER PRIMARY KEY AUTOINCREMENT, content_cipher BLOB NOT NULL, nonce BLOB NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX memories_created_idx ON memories(created_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun remember(raw: String): Long {
        val value = raw.trim().take(2000)
        if (value.isBlank()) return -1
        return try {
            val (cipherText, nonce) = encrypt(value)
            writableDatabase.insertOrThrow("memories", null, ContentValues().apply {
                put("content_cipher", cipherText)
                put("nonce", nonce)
                put("created_at", System.currentTimeMillis())
            })
        } catch (_: Exception) { -1 }
    }

    fun latest(limit: Int = 20): List<String> = readRows(limit.coerceIn(1, 50))

    fun search(query: String, limit: Int = 10): List<String> {
        val terms = query.trim().split(Regex("\\s+")).filter { it.length >= 2 }.take(6)
        if (terms.isEmpty()) return emptyList()
        return readRows(200).filter { item -> terms.any { item.contains(it, ignoreCase = true) } }
            .take(limit.coerceIn(1, 20))
    }

    fun forget(query: String): Int {
        val terms = query.trim().split(Regex("\\s+")).filter { it.length >= 2 }.take(6)
        if (terms.isEmpty()) return 0
        val ids = mutableListOf<Long>()
        readableDatabase.rawQuery("SELECT id, content_cipher, nonce FROM memories", null).use { cursor ->
            while (cursor.moveToNext()) {
                val value = runCatching { decrypt(cursor.getBlob(1), cursor.getBlob(2)) }.getOrDefault("")
                if (terms.any { value.contains(it, ignoreCase = true) }) ids += cursor.getLong(0)
            }
        }
        return ids.sumOf { id -> writableDatabase.delete("memories", "id = ?", arrayOf(id.toString())) }
    }

    fun count(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM memories", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    /** Supprime uniquement le souvenir choisi, sans toucher aux autres entrées. */
    fun deleteExact(value: String): Boolean {
        val target = value.trim()
        if (target.isBlank()) return false
        val ids = mutableListOf<Long>()
        readableDatabase.rawQuery("SELECT id, content_cipher, nonce FROM memories", null).use { cursor ->
            while (cursor.moveToNext()) {
                val decoded = runCatching { decrypt(cursor.getBlob(1), cursor.getBlob(2)) }.getOrNull()
                if (decoded == target) ids += cursor.getLong(0)
            }
        }
        return ids.any { id ->
            writableDatabase.delete("memories", "id = ?", arrayOf(id.toString())) > 0
        }
    }

    fun clearAll(): Int = writableDatabase.delete("memories", null, null)

    private fun readRows(limit: Int): List<String> {
        val result = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT content_cipher, nonce FROM memories ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                runCatching { decrypt(cursor.getBlob(0), cursor.getBlob(1)) }.getOrNull()?.let(result::add)
            }
        }
        return result
    }

    private fun encrypt(value: String): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return cipher.doFinal(value.toByteArray(Charsets.UTF_8)) to cipher.iv
    }

    private fun decrypt(value: ByteArray, nonce: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, nonce))
        return String(cipher.doFinal(value), Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }
}
