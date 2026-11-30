package com.orion.assistant.core

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

/**
 * Android production adapter for universal memory.
 *
 * SQLite stores only opaque IDs, key versions and AES-GCM ciphertext. The
 * complete record (including domain, tags, source and fingerprint) is encrypted
 * with the non-exportable Android Keystore key provider. The database resides
 * under the portable data/ tree, but its SQLite representation is Android
 * specific; use the .ormem portable adapter/codec for cross-runtime exchange.
 */
class AndroidEncryptedUniversalMemoryRepository(
    context: Context,
    databaseName: String = "android-universal-memory.db"
) : UniversalMemoryRepository, AutoCloseable {
    private val app = context.applicationContext
    private val keyManager = AndroidPortableDataKeyManager(app)
    private val databaseFile: File
    private val database: SQLiteDatabase
    private val monitor = Any()

    init {
        val root = File(app.filesDir, "data")
        require(root.exists() || root.mkdirs()) { "Impossible de créer data/." }
        require(!Files.isSymbolicLink(root.toPath()) && Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS)) { "data/ ne doit pas être un lien symbolique ou un fichier." }
        val memory = File(root, "memory")
        require(memory.exists() || memory.mkdir()) { "Impossible de créer data/memory/." }
        require(!Files.isSymbolicLink(memory.toPath()) && Files.isDirectory(memory.toPath(), LinkOption.NOFOLLOW_LINKS)) { "Répertoire mémoire non sûr." }
        require(databaseName.matches(Regex("android-universal-memory(?:-[a-f0-9]{32})?\\.db"))) {
            "Nom de base mémoire non canonique."
        }
        databaseFile = File(memory, databaseName)
        require(!databaseFile.exists() || (Files.isRegularFile(databaseFile.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(databaseFile.toPath())))
        database = SQLiteDatabase.openOrCreateDatabase(databaseFile.absolutePath, null)
        database.execSQL(
            "CREATE TABLE IF NOT EXISTS universal_memory (" +
                "record_id TEXT PRIMARY KEY NOT NULL, key_version INTEGER NOT NULL, payload_cipher BLOB NOT NULL)"
        )
        database.execSQL("PRAGMA secure_delete = ON")
    }

    override fun upsert(record: MemoryRecord): Boolean = synchronized(monitor) {
        if (!valid(record)) return@synchronized false
        val existing = queryOne("SELECT record_id, key_version, payload_cipher FROM universal_memory WHERE record_id = ?", arrayOf(record.id))
        val idExists = database.rawQuery("SELECT 1 FROM universal_memory WHERE record_id = ? LIMIT 1", arrayOf(record.id)).use { it.moveToFirst() }
        if (idExists && (existing == null || existing.domain != record.domain || existing.fingerprint != record.fingerprint)) return@synchronized false
        if (scanAll().any { it.domain == record.domain && it.fingerprint == record.fingerprint && it.id != record.id }) return@synchronized false
        runCatching {
            val encrypted = encrypt(record)
            val values = ContentValues().apply {
                put("record_id", record.id)
                put("key_version", encrypted.first)
                put("payload_cipher", encrypted.second)
            }
            database.insertWithOnConflict("universal_memory", null, values, SQLiteDatabase.CONFLICT_REPLACE) >= 0
        }.getOrDefault(false)
    }

    override fun get(id: String): MemoryRecord? = synchronized(monitor) {
        if (!ID_PATTERN.matches(id)) return@synchronized null
        queryOne("SELECT record_id, key_version, payload_cipher FROM universal_memory WHERE record_id = ?", arrayOf(id))
    }

    override fun findByFingerprint(domain: MemoryDomain, fingerprint: String): MemoryRecord? = synchronized(monitor) {
        if (!HASH_PATTERN.matches(fingerprint)) return@synchronized null
        scanAll().firstOrNull { it.domain == domain && it.fingerprint == fingerprint }
    }

    override fun search(request: MemorySearchRequest): List<MemoryRecord> = synchronized(monitor) {
        if (request.limit !in 1..10_000 || request.domains.isEmpty()) return@synchronized emptyList()
        scanAll().asSequence().filter { it.domain in request.domains }
            .sortedWith(compareByDescending<MemoryRecord> { it.updatedAtEpochMillis }.thenBy { it.id })
            .take(request.limit).toList()
    }

    override fun count(domain: MemoryDomain?): Long = synchronized(monitor) {
        if (domain == null) {
            database.rawQuery("SELECT COUNT(*) FROM universal_memory", null).use {
                if (it.moveToFirst()) it.getLong(0) else 0L
            }
        } else scanAll().count { it.domain == domain }.toLong()
    }

    override fun delete(id: String): Boolean = synchronized(monitor) {
        if (!ID_PATTERN.matches(id)) return@synchronized false
        database.delete("universal_memory", "record_id = ?", arrayOf(id)) == 1
    }

    override fun deleteDomain(domain: MemoryDomain): Int = synchronized(monitor) {
        // Decrypt and validate the full table before any destructive SQL.
        val ids = scanAll().filter { it.domain == domain }.map { it.id }
        database.beginTransaction()
        try {
            var deleted = 0
            ids.forEach { id ->
                deleted += database.delete("universal_memory", "record_id = ?", arrayOf(id))
            }
            database.setTransactionSuccessful()
            deleted
        } finally {
            database.endTransaction()
        }
    }

    /**
     * Runs a key-revocation action while writes/deletes are excluded, after every
     * encrypted row has been decrypted and validated. Corrupt rows fail closed.
     */
    internal fun revokeKeyIfUnused(version: Int, revoke: () -> Boolean): Boolean = synchronized(monitor) {
        require(version > 0)
        scanAll()
        val referenced = database.rawQuery(
            "SELECT 1 FROM universal_memory WHERE key_version = ? LIMIT 1",
            arrayOf(version.toString())
        ).use { it.moveToFirst() }
        if (referenced) false else revoke()
    }

    private fun scanAll(): List<MemoryRecord> {
        val records = ArrayList<MemoryRecord>()
        database.rawQuery(
            "SELECT record_id, key_version, payload_cipher FROM universal_memory ORDER BY record_id",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                records += decodeRow(cursor) ?: throw IllegalStateException(
                    "Mémoire chiffrée illisible; aucune donnée n'est supprimée."
                )
            }
        }
        return records
    }

    private fun queryOne(sql: String, args: Array<String>): MemoryRecord? =
        database.rawQuery(sql, args).use { cursor ->
            if (!cursor.moveToFirst()) null else decodeRow(cursor)
        }

    private fun decodeRow(cursor: Cursor): MemoryRecord? = runCatching {
        val id = cursor.getString(0)
        val keyVersion = cursor.getInt(1)
        val ciphertext = cursor.getBlob(2)
        require(ID_PATTERN.matches(id) && keyVersion > 0 && ciphertext.isNotEmpty())
        val clear = ByteArrayOutputStream()
        keyManager.decryptPayloadToStaging(
            ByteArrayInputStream(ciphertext), clear, BUNDLE_ID, relativePath(id), keyVersion, MAX_RECORD_BYTES.toLong()
        )
        decode(clear.toByteArray())?.also { require(it.id == id && valid(it)) }
    }.getOrNull()

    private fun encrypt(record: MemoryRecord): Pair<Int, ByteArray> {
        val keyVersion = keyManager.keyInventory().activeEncryptionVersion
        val output = ByteArrayOutputStream()
        keyManager.encryptPayload(
            ByteArrayInputStream(encode(record)), output, BUNDLE_ID, relativePath(record.id),
            keyVersion, MAX_RECORD_BYTES.toLong()
        )
        return keyVersion to output.toByteArray()
    }

    private fun encode(record: MemoryRecord): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(FORMAT_VERSION)
            out.writeUTF(record.id)
            out.writeUTF(record.domain.name)
            out.writeUTF(record.category)
            out.writeUTF(record.subject)
            out.writeUTF(record.content)
            out.writeUTF(record.source)
            out.writeInt(record.tags.size)
            record.tags.sorted().forEach(out::writeUTF)
            out.writeLong(record.createdAtEpochMillis)
            out.writeLong(record.updatedAtEpochMillis)
            out.writeInt(record.importance)
            out.writeUTF(record.fingerprint)
        }
        return bytes.toByteArray().also { require(it.size <= MAX_RECORD_BYTES) }
    }

    private fun decode(bytes: ByteArray): MemoryRecord? = runCatching {
        require(bytes.size in 1..MAX_RECORD_BYTES)
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readInt() == FORMAT_VERSION)
            val id = input.readUTF()
            val domain = MemoryDomain.valueOf(input.readUTF())
            val category = input.readUTF()
            val subject = input.readUTF()
            val content = input.readUTF()
            val source = input.readUTF()
            val tagCount = input.readInt()
            require(tagCount in 0..32)
            val tags = (0 until tagCount).map { input.readUTF() }.toSortedSet()
            require(tags.size == tagCount)
            val created = input.readLong()
            val updated = input.readLong()
            val importance = input.readInt()
            val fingerprint = input.readUTF()
            require(input.available() == 0)
            MemoryRecord(id, domain, category, subject, content, source, tags, created, updated, importance, fingerprint)
        }
    }.getOrNull()

    private fun valid(r: MemoryRecord): Boolean =
        ID_PATTERN.matches(r.id) && HASH_PATTERN.matches(r.fingerprint) &&
            r.category.isNotBlank() && r.category.length <= 50 &&
            r.subject.isNotBlank() && r.subject.length <= 300 &&
            r.content.isNotBlank() && r.content.length <= 10_000 &&
            r.source.length <= 1_000 && r.tags.size <= 32 &&
            r.tags.all { it.isNotBlank() && it.length <= 48 } &&
            r.createdAtEpochMillis >= 0 && r.updatedAtEpochMillis >= r.createdAtEpochMillis &&
            r.importance in 0..100

    private fun relativePath(id: String) = "records/" + id

    override fun close() = synchronized(monitor) { database.close() }

    companion object {
        private const val BUNDLE_ID = "00000000000000000000000000000001"
        private const val FORMAT_VERSION = 1
        private const val MAX_RECORD_BYTES = 64 * 1024
        private val ID_PATTERN = Regex("[a-f0-9]{32}")
        private val HASH_PATTERN = Regex("[a-f0-9]{64}")
    }
}
