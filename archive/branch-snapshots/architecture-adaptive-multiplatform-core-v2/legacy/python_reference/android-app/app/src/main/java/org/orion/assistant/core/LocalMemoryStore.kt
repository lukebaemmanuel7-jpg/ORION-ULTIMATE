package org.orion.assistant.core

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

/**
 * Mémoire locale chiffrée au repos avec AES-256-GCM et une clé non exportable
 * conservée dans Android Keystore. Les recherches sont effectuées après
 * déchiffrement en mémoire afin de ne pas indexer le texte en clair dans SQLite.
 */
class LocalMemoryStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "orion_native_memory.db", null, 3) {
    companion object {
        private const val KEY_ALIAS = "orion.memory.aes256.v1"
        private const val TABLE = "memories"
    }

    override fun onCreate(db: SQLiteDatabase) {
        createEncryptedTable(db, TABLE)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE memories ADD COLUMN category TEXT NOT NULL DEFAULT 'general'")
        }
        if (oldVersion < 3) migrateToEncrypted(db)
    }

    private fun createEncryptedTable(db: SQLiteDatabase, table: String) {
        db.execSQL("CREATE TABLE $table (id INTEGER PRIMARY KEY AUTOINCREMENT, content_cipher BLOB NOT NULL, nonce BLOB NOT NULL, category TEXT NOT NULL DEFAULT 'general', created_at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX ${table}_created_idx ON $table(created_at DESC)")
    }

    private fun migrateToEncrypted(db: SQLiteDatabase) {
        val oldRows = mutableListOf<Triple<Long, String, Long>>()
        val oldCategories = mutableMapOf<Long, String>()
        db.rawQuery("SELECT id, content, category, created_at FROM memories", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                oldRows.add(Triple(id, c.getString(1), c.getLong(3)))
                oldCategories[id] = c.getString(2) ?: "general"
            }
        }
        db.execSQL("DROP TABLE IF EXISTS memories_encrypted")
        createEncryptedTable(db, "memories_encrypted")
        oldRows.forEach { (id, content, createdAt) ->
            val encrypted = encrypt(content)
            db.insertOrThrow("memories_encrypted", null, ContentValues().apply {
                put("id", id)
                put("content_cipher", encrypted.first)
                put("nonce", encrypted.second)
                put("category", oldCategories[id] ?: "general")
                put("created_at", createdAt)
            })
        }
        db.execSQL("DROP TABLE memories")
        db.execSQL("ALTER TABLE memories_encrypted RENAME TO memories")
        db.execSQL("DROP INDEX IF EXISTS memories_encrypted_created_idx")
        db.execSQL("CREATE INDEX memories_created_idx ON memories(created_at DESC)")
    }

    fun remember(content: String, category: String = "general"): Long {
        val clean = content.trim().take(2000)
        if (clean.isBlank()) return -1
        return try {
            val encrypted = encrypt(clean)
            writableDatabase.insert("memories", null, ContentValues().apply {
                put("content_cipher", encrypted.first)
                put("nonce", encrypted.second)
                put("category", category.trim().take(40).ifBlank { "general" })
                put("created_at", System.currentTimeMillis())
            })
        } catch (_: Exception) { -1 }
    }

    fun latest(limit: Int = 10): List<String> = readAll(limit.coerceIn(1, 50))

    fun search(query: String, limit: Int = 5): List<String> {
        val terms = query.trim().split(Regex("\\s+")).filter { it.length >= 2 }.take(6)
        if (terms.isEmpty()) return latest(limit)
        return readAll(100).filter { item -> terms.any { item.contains(it, ignoreCase = true) } }.take(limit.coerceIn(1, 20))
    }

    fun forget(query: String): Int {
        val terms = query.trim().split(Regex("\\s+")).filter { it.length >= 2 }.take(6)
        if (terms.isEmpty()) return 0
        val matches = mutableListOf<Long>()
        readableDatabase.rawQuery("SELECT id, content_cipher, nonce FROM memories ORDER BY created_at DESC LIMIT 500", null).use { c ->
            while (c.moveToNext()) {
                val clear = try { decrypt(c.getBlob(1), c.getBlob(2)) } catch (_: Exception) { "" }
                if (terms.any { clear.contains(it, ignoreCase = true) }) matches.add(c.getLong(0))
            }
        }
        var removed = 0
        matches.forEach { id -> removed += writableDatabase.delete("memories", "id = ?", arrayOf(id.toString())) }
        return removed
    }

    fun clearAll(): Int = writableDatabase.delete("memories", null, null)

    fun count(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM memories", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun readAll(limit: Int): List<String> {
        val items = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT content_cipher, nonce FROM memories ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                try { items.add(decrypt(c.getBlob(0), c.getBlob(1))) }
                catch (_: Exception) { items.add("[Souvenir illisible — clé de chiffrement indisponible]") }
            }
        }
        return items
    }

    private fun encrypt(clearText: String): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return cipher.doFinal(clearText.toByteArray(Charsets.UTF_8)) to cipher.iv
    }

    private fun decrypt(cipherText: ByteArray, nonce: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, nonce))
        return String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }
}
