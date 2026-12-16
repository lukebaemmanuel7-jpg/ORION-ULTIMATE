package com.orion.assistant.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.CodingErrorAction
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android durable outbox metadata store.
 *
 * Only identifiers, digests and delivery state are persisted; memory payloads never
 * enter this journal. The snapshot is AES-GCM encrypted with an Android Keystore key
 * and replaced atomically. A missing file with an existing key is treated as data
 * loss, not as an empty outbox.
 */
class AndroidKeystoreSyncJournalStore(
    context: Context,
    private val maxEntries: Int = OrionSyncJournal.DEFAULT_CAPACITY
) : OrionSyncJournalStore {
    private val appContext = context.applicationContext
    private val file = AtomicFile(java.io.File(appContext.noBackupFilesDir, FILE_NAME))
    private val federationGate = AndroidOrionFederationGate(context)

    init {
        require(maxEntries in 1..OrionSyncJournal.MAX_CAPACITY)
    }

    @Synchronized
    override fun loadAll(): List<OrionSyncJournalEntry> = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        val base = file.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        if (!base.exists() && !backup.exists()) {
            check(existingKey() == null) {
                "Journal de synchronisation absent alors que sa clé existe; récupération requise."
            }
            emptyList()
        } else {
            val encrypted = file.openRead().use { it.readBytes() }
            require(encrypted.size in (MAGIC.size + NONCE_BYTES + TAG_BYTES)..MAX_FILE_BYTES)
            val nonce = encrypted.copyOfRange(MAGIC.size, MAGIC.size + NONCE_BYTES)
            require(encrypted.copyOfRange(0, MAGIC.size).contentEquals(MAGIC))
            val ciphertext = encrypted.copyOfRange(MAGIC.size + NONCE_BYTES, encrypted.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(MAGIC)
            val clear = cipher.doFinal(ciphertext)
            try {
                decode(clear)
            } finally {
                clear.fill(0)
            }
        }
    }

    @Synchronized
    override fun put(entry: OrionSyncJournalEntry): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen() runCatching {
        require(validEntry(entry))
        val current = loadAll().associateBy { it.id }.toMutableMap()
        require(entry.id in current || current.size < maxEntries)
        current[entry.id] = entry
        writeSnapshot(current.values.sortedWith(
            compareBy<OrionSyncJournalEntry> { it.createdAtEpochSeconds }.thenBy { it.id }
        ))
    }.isSuccess }

    @Synchronized
    override fun remove(id: String): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        runCatching {
            val current = loadAll().associateBy { it.id }.toMutableMap()
            if (current.remove(id) == null) {
                false
            } else {
                writeSnapshot(current.values.sortedWith(
                    compareBy<OrionSyncJournalEntry> { it.createdAtEpochSeconds }.thenBy { it.id }
                ))
                true
            }
        }.getOrDefault(false)
    }

    private fun writeSnapshot(entries: List<OrionSyncJournalEntry>) {
        require(entries.size <= maxEntries && entries.all(::validEntry))
        val clear = encode(entries)
        try {
            require(clear.size <= MAX_CLEAR_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
            cipher.updateAAD(MAGIC)
            val encrypted = MAGIC + nonce + cipher.doFinal(clear)
            require(encrypted.size <= MAX_FILE_BYTES)
            val stream = file.startWrite()
            try {
                stream.write(encrypted)
                stream.fd.sync()
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
        } finally {
            clear.fill(0)
        }
    }

    private fun encode(entries: List<OrionSyncJournalEntry>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(VERSION)
            out.writeInt(entries.size)
            entries.forEach { e ->
                out.writeText(e.id, 120)
                out.writeText(e.peerDeviceId, 80)
                out.writeInt(e.batchIndex)
                out.writeText(e.batchDigest, 64)
                out.writeInt(e.itemIds.size)
                e.itemIds.forEach { out.writeText(it, 128) }
                out.writeText(e.state.name, 24)
                out.writeInt(e.attempts)
                out.writeLong(e.createdAtEpochSeconds)
                out.writeLong(e.updatedAtEpochSeconds)
                out.writeLong(e.nextAttemptAtEpochSeconds)
                out.writeBoolean(e.lastErrorCode != null)
                e.lastErrorCode?.let { out.writeText(it, 64) }
            }
        }
        return bytes.toByteArray()
    }

    private fun decode(clear: ByteArray): List<OrionSyncJournalEntry> {
        require(clear.size in MIN_CLEAR_BYTES..MAX_CLEAR_BYTES)
        val input = DataInputStream(ByteArrayInputStream(clear))
        require(input.readInt() == VERSION)
        val count = input.readInt()
        require(count in 0..maxEntries)
        val result = ArrayList<OrionSyncJournalEntry>(count)
        repeat(count) {
            val id = input.readText(120)
            val peer = input.readText(80)
            val index = input.readInt()
            val digest = input.readText(64)
            val itemCount = input.readInt()
            require(itemCount in 1..OrionSyncJournal.MAX_ITEMS_HARD_LIMIT)
            val items = List(itemCount) { input.readText(128) }
            val state = OrionSyncJournalState.valueOf(input.readText(24))
            val attempts = input.readInt()
            val created = input.readLong()
            val updated = input.readLong()
            val next = input.readLong()
            val error = if (input.readBoolean()) input.readText(64) else null
            result += OrionSyncJournalEntry(id, peer, index, digest, items, state,
                attempts, created, updated, next, error)
        }
        require(input.available() == 0)
        require(result.map { it.id }.distinct().size == result.size)
        require(result.all(::validEntry))
        return result
    }

    private fun validEntry(e: OrionSyncJournalEntry): Boolean =
        e.id.matches(Regex("[A-Za-z0-9_.:-]{8,120}")) &&
            e.peerDeviceId.matches(Regex("[A-Za-z0-9._-]{8,80}")) &&
            e.batchIndex in 0..1_000_000 && e.batchDigest.matches(Regex("[a-f0-9]{64}")) &&
            e.itemIds.isNotEmpty() && e.itemIds.size <= OrionSyncJournal.MAX_ITEMS_HARD_LIMIT &&
            e.itemIds.distinct().size == e.itemIds.size &&
            e.itemIds.all { it.matches(Regex("[A-Za-z0-9_.:-]{1,128}")) } &&
            e.attempts in 0..OrionSyncJournal.MAX_ATTEMPTS_HARD_LIMIT &&
            e.createdAtEpochSeconds > 0 && e.updatedAtEpochSeconds >= e.createdAtEpochSeconds &&
            e.nextAttemptAtEpochSeconds >= e.createdAtEpochSeconds &&
            (e.lastErrorCode?.matches(Regex("[A-Z][A-Z0-9_]{1,63}")) ?: true)

    private fun DataOutputStream.writeText(value: String, maxBytes: Int) {
        val encoded = value.toByteArray(StandardCharsets.UTF_8)
        require(encoded.isNotEmpty() && encoded.size <= maxBytes)
        writeInt(encoded.size)
        write(encoded)
    }

    private fun DataInputStream.readText(maxBytes: Int): String {
        val size = readInt()
        require(size in 1..maxBytes && size <= available())
        val encoded = ByteArray(size).also(::readFully)
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(encoded)).toString()
    }

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return store.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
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

    companion object {
        private val PROCESS_LOCK = Any()
        private val random = SecureRandom()
        private val MAGIC = "ORION-SYNC-JOURNAL-AEAD-V1".toByteArray(StandardCharsets.US_ASCII)
        private const val VERSION = 1
        private const val FILE_NAME = "orion-sync-journal.enc"
        private const val KEY_ALIAS = "orion.sync-journal.aes256.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private const val MIN_CLEAR_BYTES = 8
        private const val MAX_CLEAR_BYTES = 8 * 1024 * 1024
        private val MAX_FILE_BYTES = MAX_CLEAR_BYTES + MAGIC.size + NONCE_BYTES + TAG_BYTES
    }
}
