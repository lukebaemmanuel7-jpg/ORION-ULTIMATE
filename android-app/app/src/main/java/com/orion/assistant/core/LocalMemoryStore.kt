package com.orion.assistant.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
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
class LocalMemoryStore(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    resolveDatabasePath(context.applicationContext),
    null,
    3
) {
    companion object {
        private const val KEY_ALIAS = "orion.memory.aes256.v1"
        private const val TABLE = "memories"

        /**
         * Place la base dans ORION_DATA/memory. Si une ancienne version l'avait
         * créée dans databases/, elle est checkpointée puis copiée sans supprimer
         * l'original : les données existantes restent récupérables en cas d'échec.
         */
        private fun resolveDatabasePath(context: Context): String {
            val target = java.io.File(OrionStorageLayout(context).memory, "orion_native_memory.db")
            if (target.isFile) return target.absolutePath

            val legacy = context.getDatabasePath("orion_native_memory.db")
            if (legacy.isFile) {
                val database = SQLiteDatabase.openDatabase(
                    legacy.absolutePath, null, SQLiteDatabase.OPEN_READWRITE
                )
                try {
                    database.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { cursor ->
                        if (cursor.moveToFirst() && cursor.getInt(0) != 0) {
                            throw IllegalStateException("Impossible de sécuriser l'ancienne base mémoire avant migration.")
                        }
                    }
                } finally {
                    database.close()
                }

                val temporary = java.io.File(target.parentFile, target.name + ".migration")
                temporary.delete()
                legacy.copyTo(temporary, overwrite = true)
                java.io.FileOutputStream(temporary, true).use { it.fd.sync() }
                if (!temporary.renameTo(target)) {
                    temporary.delete()
                    throw IllegalStateException("Impossible de déplacer la mémoire vers ORION_DATA.")
                }
            }
            return target.absolutePath
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        createEncryptedTable(db, TABLE)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.execSQL("CREATE INDEX IF NOT EXISTS memories_category_idx ON memories(category)")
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
            val normalizedCategory = category.trim().take(40).ifBlank { "general" }
            val db = writableDatabase
            val id = db.insert("memories", null, ContentValues().apply {
                put("content_cipher", encrypted.first)
                put("nonce", encrypted.second)
                put("category", normalizedCategory)
                put("created_at", System.currentTimeMillis())
            })
            if (id > 0 && normalizedCategory == "conversation") {
                db.execSQL("DELETE FROM memories WHERE category = 'conversation' AND id NOT IN (SELECT id FROM memories WHERE category = 'conversation' ORDER BY id DESC LIMIT 500)")
            }
            id
        } catch (_: Exception) { -1 }
    }

    fun latest(limit: Int = 10): List<String> = readAll(limit.coerceIn(1, 50), includeConversation = false)

    /** Historique de chat chiffré avec la même protection AES-GCM que les souvenirs. */
    fun saveConversationEntry(entry: String): Long = remember(entry, "conversation")

    /** Migration atomique de l'ancien historique : aucun effacement si un insert échoue. */
    fun saveConversationEntries(entries: List<String>): Boolean {
        val prepared = entries.mapNotNull { raw ->
            val clean = raw.trim().take(4000)
            if (clean.isBlank()) null else encrypt(clean)
        }
        val db = writableDatabase
        db.beginTransaction()
        return try {
            prepared.forEach { encrypted ->
                db.insertOrThrow("memories", null, ContentValues().apply {
                    put("content_cipher", encrypted.first)
                    put("nonce", encrypted.second)
                    put("category", "conversation")
                    put("created_at", System.currentTimeMillis())
                })
            }
            db.setTransactionSuccessful()
            true
        } catch (_: Exception) {
            false
        } finally {
            db.endTransaction()
        }
    }

    fun conversationHistory(limit: Int = 200): List<String> {
        val rows = mutableListOf<Pair<Long, String>>()
        readableDatabase.rawQuery(
            "SELECT id, content_cipher, nonce FROM memories WHERE category = 'conversation' ORDER BY id DESC LIMIT ?",
            arrayOf(limit.coerceIn(1, 400).toString())
        ).use { c ->
            while (c.moveToNext()) {
                try { rows.add(c.getLong(0) to decrypt(c.getBlob(1), c.getBlob(2))) }
                catch (_: Exception) { rows.add(c.getLong(0) to "[Message illisible — clé de chiffrement indisponible]") }
            }
        }
        return rows.asReversed().map { it.second }
    }

    fun clearConversationHistory(): Int = writableDatabase.delete("memories", "category = ?", arrayOf("conversation"))

    fun search(query: String, limit: Int = 5): List<String> {
        val terms = query.trim().split(Regex("\\s+")).filter { it.length >= 2 }.take(6)
        if (terms.isEmpty()) return latest(limit)
        return readAll(100, includeConversation = false).filter { item -> terms.any { item.contains(it, ignoreCase = true) } }.take(limit.coerceIn(1, 20))
    }

    fun forget(query: String): Int {
        val terms = query.trim().split(Regex("\\s+")).filter { it.length >= 2 }.take(6)
        if (terms.isEmpty()) return 0
        val matches = mutableListOf<Long>()
        readableDatabase.rawQuery("SELECT id, content_cipher, nonce FROM memories WHERE category <> 'conversation' ORDER BY created_at DESC LIMIT 500", null).use { c ->
            while (c.moveToNext()) {
                val clear = try { decrypt(c.getBlob(1), c.getBlob(2)) } catch (_: Exception) { "" }
                if (terms.any { clear.contains(it, ignoreCase = true) }) matches.add(c.getLong(0))
            }
        }
        var removed = 0
        matches.forEach { id -> removed += writableDatabase.delete("memories", "id = ?", arrayOf(id.toString())) }
        return removed
    }

    /** Exporte les lignes déchiffrées pour une sauvegarde protégée par phrase secrète. */
    fun exportSnapshot(): String {
        val snapshot = JSONArray()
        readableDatabase.rawQuery(
            "SELECT content_cipher, nonce, category, created_at FROM memories ORDER BY id ASC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val clear = decrypt(cursor.getBlob(0), cursor.getBlob(1))
                snapshot.put(JSONObject()
                    .put("content", clear)
                    .put("category", cursor.getString(2))
                    .put("createdAt", cursor.getLong(3)))
            }
        }
        return snapshot.toString()
    }

    /** Exporte les souvenirs personnels uniquement ; l'historique de chat reste local. */
    fun exportPersonalSnapshot(): String {
        val snapshot = JSONArray()
        readableDatabase.rawQuery(
            "SELECT content_cipher, nonce, category, created_at FROM memories WHERE category <> 'conversation' ORDER BY id DESC LIMIT 500",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val clear = decrypt(cursor.getBlob(0), cursor.getBlob(1))
                snapshot.put(JSONObject()
                    .put("content", clear)
                    .put("category", cursor.getString(2))
                    .put("createdAt", cursor.getLong(3)))
            }
        }
        return snapshot.toString()
    }

    /** Importe un lot fusionné sans accepter ni remplacer l'historique conversationnel. */
    fun importPersonalSnapshot(snapshot: String): Int {
        val incoming = JSONArray(snapshot)
        val filtered = JSONArray()
        for (index in 0 until incoming.length()) {
            val item = incoming.optJSONObject(index) ?: continue
            if (item.optString("category") == "conversation") continue
            filtered.put(item)
        }
        return importSnapshot(filtered.toString())
    }

    /** Fusionne une sauvegarde validée sans effacer les données déjà présentes. */
    fun importSnapshot(snapshot: String): Int {
        val array = JSONArray(snapshot)
        require(array.length() <= 2000) { "Sauvegarde mémoire trop volumineuse." }
        val rows = (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val content = item.optString("content").trim().take(4000)
            val category = item.optString("category", "general").replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
                .ifBlank { "general" }
            if (content.isBlank()) null else Triple(content, category, item.optLong("createdAt", System.currentTimeMillis()))
        }
        val db = writableDatabase
        val known = HashSet<String>()
        readableDatabase.rawQuery("SELECT content_cipher, nonce, category FROM memories", null).use { cursor ->
            while (cursor.moveToNext()) {
                runCatching {
                    known.add(cursor.getString(2) + "|" + decrypt(cursor.getBlob(0), cursor.getBlob(1)))
                }
            }
        }
        db.beginTransaction()
        var inserted = 0
        try {
            rows.forEach { (content, category, createdAt) ->
                if (known.add(category + "|" + content)) {
                    val encrypted = encrypt(content)
                    db.insertOrThrow("memories", null, ContentValues().apply {
                        put("content_cipher", encrypted.first)
                        put("nonce", encrypted.second)
                        put("category", category)
                        put("created_at", createdAt.coerceAtLeast(0L))
                    })
                    inserted++
                }
            }
            db.execSQL("DELETE FROM memories WHERE category = 'conversation' AND id NOT IN (SELECT id FROM memories WHERE category = 'conversation' ORDER BY id DESC LIMIT 500)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return inserted
    }

    fun clearAll(): Int = writableDatabase.delete("memories", "category <> ?", arrayOf("conversation"))

    fun count(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM memories WHERE category <> 'conversation'", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun readAll(limit: Int, includeConversation: Boolean = true): List<String> {
        val items = mutableListOf<String>()
        val sql = if (includeConversation) {
            "SELECT content_cipher, nonce FROM memories ORDER BY created_at DESC LIMIT ?"
        } else {
            "SELECT content_cipher, nonce FROM memories WHERE category <> 'conversation' ORDER BY created_at DESC LIMIT ?"
        }
        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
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
