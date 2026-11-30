package com.orion.assistant.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.CodingErrorAction
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

/**
 * Android SQLite outbox adapter. Each journal row is AES-GCM encrypted with the
 * app's non-exportable Keystore key; record ID and key generation are the only
 * clear-text columns. Every mutation is a SQLite transaction.
 *
 * Construct/use on a worker thread (never the main thread). The store is
 * process-local synchronized; SQLite provides transaction durability.
 */
class AndroidEncryptedOrionSyncJournalStore(
    context: Context,
    databaseName: String = "orion-sync-journal.db",
    private val capacity: Int = OrionSyncJournal.DEFAULT_CAPACITY
) : OrionSyncJournalStore, AutoCloseable {
    private val app = context.applicationContext
    private val keyManager = AndroidPortableDataKeyManager(app)
    private val monitor = Any()
    private val database: SQLiteDatabase

    init {
        require(databaseName == "orion-sync-journal.db")
        require(capacity in 1..OrionSyncJournal.MAX_CAPACITY)
        val dataRoot = java.io.File(app.filesDir, "data")
        require(dataRoot.exists() || dataRoot.mkdir())
        require(!Files.isSymbolicLink(dataRoot.toPath()) &&
            Files.isDirectory(dataRoot.toPath(), LinkOption.NOFOLLOW_LINKS))
        val syncRoot = java.io.File(dataRoot, "sync")
        require(syncRoot.exists() || syncRoot.mkdir())
        require(!Files.isSymbolicLink(syncRoot.toPath()) &&
            Files.isDirectory(syncRoot.toPath(), LinkOption.NOFOLLOW_LINKS))
        val dbFile = java.io.File(syncRoot, databaseName)
        require(!dbFile.exists() || (Files.isRegularFile(dbFile.toPath(), LinkOption.NOFOLLOW_LINKS) &&
            !Files.isSymbolicLink(dbFile.toPath())))
        database = SQLiteDatabase.openOrCreateDatabase(dbFile.absolutePath, null)
        database.execSQL("PRAGMA journal_mode=WAL")
        database.execSQL("PRAGMA synchronous=FULL")
        database.execSQL("PRAGMA secure_delete=ON")
        database.execSQL(
            "CREATE TABLE IF NOT EXISTS sync_journal (" +
                "entry_id TEXT PRIMARY KEY NOT NULL, key_version INTEGER NOT NULL, payload_cipher BLOB NOT NULL)"
        )
        database.execSQL("CREATE INDEX IF NOT EXISTS idx_sync_journal_key_version ON sync_journal(key_version)")
        // Fail closed if the persisted database already exceeds this configured policy.
        val count = database.rawQuery("SELECT COUNT(*) FROM sync_journal", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        require(count <= capacity) { "Journal Android supérieur à sa capacité configurée." }
    }

    override fun loadAll(): List<OrionSyncJournalEntry> = synchronized(monitor) {
        val result = ArrayList<OrionSyncJournalEntry>()
        database.rawQuery(
            "SELECT entry_id,key_version,payload_cipher FROM sync_journal ORDER BY entry_id", null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val version = cursor.getInt(1)
                val encrypted = cursor.getBlob(2)
                require(validId(id) && version > 0 && encrypted.isNotEmpty())
                val clear = ByteArrayOutputStream()
                keyManager.decryptPayloadToStaging(
                    ByteArrayInputStream(encrypted), clear, BUNDLE_ID, relativePath(id),
                    version, MAX_ENTRY_BYTES.toLong()
                )
                val entry = decode(clear.toByteArray())
                require(entry.id == id)
                result += entry
            }
        }
        require(result.size <= capacity && result.map { it.id }.distinct().size == result.size)
        result
    }

    override fun put(entry: OrionSyncJournalEntry): Boolean = synchronized(monitor) {
        if (!validEntry(entry)) return@synchronized false
        runCatching {
            val currentCount = database.rawQuery(
                "SELECT COUNT(*) FROM sync_journal WHERE entry_id != ?",
                arrayOf(entry.id)
            ).use { if (it.moveToFirst()) it.getInt(0) else 0 }
            if (currentCount >= capacity) return@synchronized false
            val clear = encode(entry)
            val encrypted = ByteArrayOutputStream()
            val keyVersion = keyManager.keyInventory().activeEncryptionVersion
            keyManager.encryptPayload(
                ByteArrayInputStream(clear), encrypted, BUNDLE_ID, relativePath(entry.id),
                keyVersion, MAX_ENTRY_BYTES.toLong()
            )
            val values = ContentValues().apply {
                put("entry_id", entry.id)
                put("key_version", keyVersion)
                put("payload_cipher", encrypted.toByteArray())
            }
            database.beginTransaction()
            try {
                if (database.insertWithOnConflict(
                    "sync_journal", null, values, SQLiteDatabase.CONFLICT_REPLACE
                ) < 0) return@runCatching false
                database.setTransactionSuccessful()
                true
            } finally {
                database.endTransaction()
            }
        }.getOrDefault(false)
    }

    override fun remove(id: String): Boolean = synchronized(monitor) {
        if (!validId(id)) return@synchronized false
        runCatching {
            database.beginTransaction()
            try {
                val deleted = database.delete("sync_journal", "entry_id = ?", arrayOf(id)) == 1
                database.setTransactionSuccessful()
                deleted
            } finally {
                database.endTransaction()
            }
        }.getOrDefault(false)
    }

    private fun encode(e: OrionSyncJournalEntry): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.write(MAGIC); out.writeInt(VERSION)
            out.writeString(e.id, 120)
            out.writeString(e.peerDeviceId, 80)
            out.writeInt(e.batchIndex)
            out.writeString(e.batchDigest, 64)
            out.writeInt(e.itemIds.size)
            e.itemIds.forEach { out.writeString(it, 128) }
            out.writeString(e.state.name, 24)
            out.writeInt(e.attempts)
            out.writeLong(e.createdAtEpochSeconds)
            out.writeLong(e.updatedAtEpochSeconds)
            out.writeLong(e.nextAttemptAtEpochSeconds)
            out.writeBoolean(e.lastErrorCode != null)
            e.lastErrorCode?.let { out.writeString(it, 64) }
        }
        return bytes.toByteArray().also { require(it.size <= MAX_ENTRY_BYTES) }
    }

    private fun decode(bytes: ByteArray): OrionSyncJournalEntry {
        require(bytes.size in (MAGIC.size + 4 + 4)..MAX_ENTRY_BYTES)
        return DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val magic = ByteArray(MAGIC.size).also(input::readFully)
            require(magic.contentEquals(MAGIC) && input.readInt() == VERSION)
            val id = input.readString(120)
            val peer = input.readString(80)
            val index = input.readInt()
            val digest = input.readString(64)
            val count = input.readInt()
            require(count in 1..OrionSyncJournal.MAX_ITEMS_HARD_LIMIT)
            val items = List(count) { input.readString(128) }
            val state = OrionSyncJournalState.valueOf(input.readString(24))
            val attempts = input.readInt()
            val created = input.readLong()
            val updated = input.readLong()
            val next = input.readLong()
            val error = if (input.readBoolean()) input.readString(64) else null
            require(input.available() == 0)
            OrionSyncJournalEntry(id, peer, index, digest, items, state, attempts, created, updated, next, error)
                .also { require(validEntry(it)) }
        }
    }

    private fun validEntry(e: OrionSyncJournalEntry): Boolean =
        validId(e.id) && e.peerDeviceId.matches(Regex("[A-Za-z0-9._-]{8,80}")) &&
            e.batchIndex in 0..1_000_000 && e.batchDigest.matches(Regex("[a-f0-9]{64}")) &&
            e.itemIds.isNotEmpty() && e.itemIds.size <= OrionSyncJournal.MAX_ITEMS_HARD_LIMIT &&
            e.itemIds.distinct().size == e.itemIds.size &&
            e.itemIds.all { it.matches(Regex("[A-Za-z0-9_.:-]{1,128}")) } &&
            e.attempts in 0..OrionSyncJournal.MAX_ATTEMPTS_HARD_LIMIT &&
            e.createdAtEpochSeconds > 0 && e.updatedAtEpochSeconds >= e.createdAtEpochSeconds &&
            e.nextAttemptAtEpochSeconds >= e.createdAtEpochSeconds &&
            (e.lastErrorCode == null || e.lastErrorCode.matches(Regex("[A-Z][A-Z0-9_]{1,63}")))

    private fun validId(id: String) = id.matches(Regex("[A-Za-z0-9_.:-]{8,120}"))
    private fun relativePath(id: String) = "sync/journal/$id"
    override fun close() = synchronized(monitor) { database.close() }

    private fun DataOutputStream.writeString(value: String, maxBytes: Int) {
        val data = value.toByteArray(StandardCharsets.UTF_8)
        require(data.size <= maxBytes)
        writeInt(data.size); write(data)
    }

    private fun DataInputStream.readString(maxBytes: Int): String {
        val size = readInt()
        require(size in 0..maxBytes && size <= available())
        val data = ByteArray(size).also(::readFully)
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(data)).toString()
    }

    companion object {
        private const val BUNDLE_ID = "00000000000000000000000000000002"
        private const val VERSION = 1
        private const val MAX_ENTRY_BYTES = 64 * 1024
        private val MAGIC = byteArrayOf(0x4f, 0x52, 0x53, 0x41, 0x31)
    }
}
