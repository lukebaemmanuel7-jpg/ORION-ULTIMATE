package com.orion.assistant.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.StandardOpenOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android host implementation of the CORE external-effect journal store.
 *
 * The bounded metadata snapshot is AES-GCM encrypted with a dedicated Android
 * Keystore key. AtomicFile protects replacement; a separate OS file lock makes
 * read/modify/write operations serial across threads and app processes.
 * A missing snapshot while its key still exists is treated as data loss.
 *
 * No provider payload, credentials, authorization token or raw receipt is stored.
 */
class AndroidKeystoreExternalEffectJournalStore(
    context: Context,
    private val configuredMaxEntries: Int = OrionExternalEffectJournal.DEFAULT_CAPACITY
) : OrionExternalEffectJournalStore {
    private val appContext = context.applicationContext
    private val baseFile = File(appContext.noBackupFilesDir, FILE_NAME)
    private val atomicFile = AtomicFile(baseFile)
    private val lockFile = File(appContext.noBackupFilesDir, LOCK_FILE_NAME)

    init {
        require(configuredMaxEntries in 1..OrionExternalEffectJournal.MAX_CAPACITY)
        require(appContext.noBackupFilesDir.isDirectory ||
            appContext.noBackupFilesDir.mkdirs()) { "Cannot create private journal directory." }
    }

    override fun loadAll(): List<OrionExternalEffectEntry> = withExclusiveLock {
        loadAllLocked()
    }

    override fun get(effectId: String): OrionExternalEffectEntry? {
        require(effectId.matches(EFFECT_ID_PATTERN))
        return withExclusiveLock { loadAllLocked().firstOrNull { it.identity.effectId == effectId } }
    }

    override fun insertIfAbsent(
        entry: OrionExternalEffectEntry,
        maxEntries: Int
    ): OrionExternalEffectInsertResult = withExclusiveLock {
        try {
            if (!entry.isValid() || maxEntries !in 1..configuredMaxEntries) {
                return@withExclusiveLock OrionExternalEffectInsertResult.STORE_ERROR
            }
            val current = loadAllLocked()
            val existing = current.firstOrNull { it.identity.effectId == entry.identity.effectId }
            if (existing != null) {
                return@withExclusiveLock if (
                    existing.identity == entry.identity &&
                    existing.idempotencyKey == entry.idempotencyKey
                ) OrionExternalEffectInsertResult.EXISTING
                else OrionExternalEffectInsertResult.CONFLICT
            }
            if (current.size >= maxEntries) {
                return@withExclusiveLock OrionExternalEffectInsertResult.LIMIT_REACHED
            }
            writeSnapshotLocked(current + entry)
            OrionExternalEffectInsertResult.INSERTED
        } catch (_: Exception) {
            OrionExternalEffectInsertResult.STORE_ERROR
        }
    }

    override fun compareAndSet(
        effectId: String,
        expectedVersion: Long,
        expectedState: OrionExternalEffectState,
        replacement: OrionExternalEffectEntry
    ): Boolean = withExclusiveLock {
        try {
            if (!effectId.matches(EFFECT_ID_PATTERN) ||
                !replacement.isValid() ||
                replacement.identity.effectId != effectId ||
                replacement.version != expectedVersion + 1
            ) return@withExclusiveLock false

            val current = loadAllLocked()
            val index = current.indexOfFirst { it.identity.effectId == effectId }
            if (index < 0) return@withExclusiveLock false
            val previous = current[index]
            if (previous.version != expectedVersion || previous.state != expectedState ||
                previous.identity != replacement.identity ||
                previous.idempotencyKey != replacement.idempotencyKey ||
                previous.createdAtEpochMillis != replacement.createdAtEpochMillis ||
                previous.authorizationRef != replacement.authorizationRef ||
                replacement.updatedAtEpochMillis < previous.updatedAtEpochMillis ||
                replacement.attemptCount < previous.attemptCount
            ) return@withExclusiveLock false

            val updated = current.toMutableList().apply { this[index] = replacement }
            writeSnapshotLocked(updated)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun loadAllLocked(): List<OrionExternalEffectEntry> {
        rejectSymlink(baseFile)
        rejectSymlink(File(baseFile.absolutePath + ".bak"))
        rejectSymlink(File(baseFile.absolutePath + ".new"))
        val backup = File(baseFile.absolutePath + ".bak")
        if (!baseFile.exists() && !backup.exists()) {
            check(existingKey() == null) {
                "External-effect journal missing while its Keystore key exists; recovery required."
            }
            return emptyList()
        }

        val selectedLength = maxOf(
            if (baseFile.isFile) baseFile.length() else 0L,
            if (backup.isFile) backup.length() else 0L
        )
        require(selectedLength in MIN_ENCRYPTED_BYTES.toLong()..MAX_ENCRYPTED_BYTES.toLong()) {
            "External-effect journal size is invalid."
        }
        val encrypted = atomicFile.openRead().use { input ->
            val output = ByteArrayOutputStream(selectedLength.toInt())
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                require(total <= MAX_ENCRYPTED_BYTES)
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
        require(encrypted.size in MIN_ENCRYPTED_BYTES..MAX_ENCRYPTED_BYTES)
        require(encrypted.copyOfRange(0, MAGIC.size).contentEquals(MAGIC))
        val key = existingKey()
            ?: throw IllegalStateException("External-effect journal key is missing; recovery required.")
        val nonce = encrypted.copyOfRange(MAGIC.size, MAGIC.size + NONCE_BYTES)
        val ciphertext = encrypted.copyOfRange(MAGIC.size + NONCE_BYTES, encrypted.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(MAGIC)
        val clear = cipher.doFinal(ciphertext)
        return try {
            decode(clear)
        } finally {
            clear.fill(0)
            encrypted.fill(0)
        }
    }

    private fun writeSnapshotLocked(entries: List<OrionExternalEffectEntry>) {
        require(entries.size <= configuredMaxEntries)
        require(entries.map { it.identity.effectId }.distinct().size == entries.size)
        require(entries.all { it.isValid() })
        val ordered = entries.sortedWith(
            compareBy<OrionExternalEffectEntry> { it.createdAtEpochMillis }
                .thenBy { it.identity.effectId }
        )
        val clear = encode(ordered)
        try {
            require(clear.size in MIN_CLEAR_BYTES..MAX_CLEAR_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val nonce = requireNotNull(cipher.iv)
            require(nonce.size == NONCE_BYTES)
            cipher.updateAAD(MAGIC)
            val encrypted = MAGIC + nonce + cipher.doFinal(clear)
            require(encrypted.size <= MAX_ENCRYPTED_BYTES)
            val stream = atomicFile.startWrite()
            try {
                stream.write(encrypted)
                stream.fd.sync()
                atomicFile.finishWrite(stream)
            } catch (failure: Exception) {
                atomicFile.failWrite(stream)
                throw failure
            } finally {
                encrypted.fill(0)
            }
            // Directory fsync is supported on some Android filesystems; AtomicFile
            // already syncs the file and this best-effort step hardens the rename.
            runCatching {
                FileChannel.open(appContext.noBackupFilesDir.toPath(), StandardOpenOption.READ).use {
                    it.force(true)
                }
            }
        } finally {
            clear.fill(0)
        }
    }

    private fun encode(entries: List<OrionExternalEffectEntry>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(FORMAT_VERSION)
            out.writeInt(entries.size)
            entries.forEach { entry ->
                out.writeInt(entry.schemaVersion)
                out.writeText(entry.identity.taskId, 128)
                out.writeText(entry.identity.effectId, 128)
                out.writeText(entry.identity.providerId, 64)
                out.writeText(entry.identity.operationId, 96)
                out.writeText(entry.identity.requestSha256, 64)
                out.writeText(entry.idempotencyKey, 96)
                out.writeText(entry.state.name, 40)
                out.writeLong(entry.createdAtEpochMillis)
                out.writeLong(entry.updatedAtEpochMillis)
                out.writeLong(entry.version)
                out.writeInt(entry.attemptCount)
                out.writeText(entry.authorizationRef, 160)
                out.writeNullableText(entry.providerOperationRef, 256)
                out.writeNullableText(entry.receiptSha256, 64)
                out.writeNullableText(entry.lastErrorCode, 64)
            }
        }
        return bytes.toByteArray()
    }

    private fun decode(clear: ByteArray): List<OrionExternalEffectEntry> {
        require(clear.size in MIN_CLEAR_BYTES..MAX_CLEAR_BYTES)
        val input = DataInputStream(ByteArrayInputStream(clear))
        require(input.readInt() == FORMAT_VERSION) { "Unsupported external-effect store format." }
        val count = input.readInt()
        require(count in 0..configuredMaxEntries)
        val result = ArrayList<OrionExternalEffectEntry>(count)
        repeat(count) {
            val schema = input.readInt()
            val identity = OrionExternalEffectIdentity(
                taskId = input.readText(128),
                effectId = input.readText(128),
                providerId = input.readText(64),
                operationId = input.readText(96),
                requestSha256 = input.readText(64)
            )
            val key = input.readText(96)
            val state = OrionExternalEffectState.valueOf(input.readText(40))
            val created = input.readLong()
            val updated = input.readLong()
            val version = input.readLong()
            val attempts = input.readInt()
            val authorization = input.readText(160)
            val providerRef = input.readNullableText(256)
            val receipt = input.readNullableText(64)
            val error = input.readNullableText(64)
            result += OrionExternalEffectEntry(
                schemaVersion = schema,
                identity = identity,
                idempotencyKey = key,
                state = state,
                createdAtEpochMillis = created,
                updatedAtEpochMillis = updated,
                version = version,
                attemptCount = attempts,
                authorizationRef = authorization,
                providerOperationRef = providerRef,
                receiptSha256 = receipt,
                lastErrorCode = error
            )
        }
        require(input.available() == 0) { "Trailing data in external-effect journal." }
        require(result.map { it.identity.effectId }.distinct().size == result.size) {
            "Duplicate effect identifiers in external-effect journal."
        }
        require(result.all { it.isValid() }) { "Invalid external-effect journal entry." }
        return result
    }

    private fun DataOutputStream.writeText(value: String, maxBytes: Int) {
        val encoded = value.toByteArray(StandardCharsets.UTF_8)
        require(encoded.isNotEmpty() && encoded.size <= maxBytes)
        writeInt(encoded.size)
        write(encoded)
    }

    private fun DataOutputStream.writeNullableText(value: String?, maxBytes: Int) {
        writeBoolean(value != null)
        value?.let { writeText(it, maxBytes) }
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

    private fun DataInputStream.readNullableText(maxBytes: Int): String? =
        if (readBoolean()) readText(maxBytes) else null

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

    private fun <T> withExclusiveLock(block: () -> T): T = synchronized(PROCESS_LOCK) {
        rejectSymlink(lockFile)
        RandomAccessFile(lockFile, "rw").use { lockHandle ->
            lockHandle.channel.use { channel ->
                channel.lock().use { block() }
            }
        }
    }

    private fun rejectSymlink(file: File) {
        require(!java.nio.file.Files.isSymbolicLink(file.toPath())) {
            "Symlink is not allowed for external-effect journal files."
        }
    }

    companion object {
        private const val FILE_NAME = "orion-external-effects.enc"
        private const val LOCK_FILE_NAME = "orion-external-effects.lock"
        private const val KEY_ALIAS = "orion.external-effects.aes256.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val FORMAT_VERSION = 1
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private val MAGIC = "ORION-EXT-EFFECT-AEAD-V1".toByteArray(StandardCharsets.US_ASCII)
        private const val MIN_CLEAR_BYTES = 8
        private const val MAX_CLEAR_BYTES = 8 * 1024 * 1024
        private val MIN_ENCRYPTED_BYTES = MAGIC.size + NONCE_BYTES + TAG_BYTES + 8
        private val MAX_ENCRYPTED_BYTES = MAX_CLEAR_BYTES + MAGIC.size + NONCE_BYTES + TAG_BYTES
        private val PROCESS_LOCK = Any()
        private val EFFECT_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
    }
}
