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
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed storage for the exact immutable sync envelope.
 *
 * Ordering contract: persist this payload first, then enqueue its journal
 * metadata. On ACK, persist ACKNOWLEDGED in the journal before deleting payload.
 * A crash between those operations can leave an orphan, which is intentionally
 * retained for explicit reconciliation rather than silently discarded.
 */
class AndroidKeystoreSyncOutboxPayloadStore(context: Context) : OrionSyncOutboxPayloadStore {
    private val appContext = context.applicationContext
    private val directory = File(appContext.noBackupFilesDir, DIRECTORY_NAME)
    private val federationGate = AndroidOrionFederationGate(context)

    init {
        // Directory creation is persistent federation state. Serialize it with
        // retirement so a constructor that passed the gate cannot recreate the
        // outbox directory after the retirement transaction has removed it.
        synchronized(OrionFederationProcessLock.LOCK) {
            federationGate.requireOpen()
            ensureDirectory()
        }
    }

    @Synchronized
    override fun put(payload: OrionSyncOutboxPayload): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        runCatching {
            val snapshot = payload.detachedCopy()
            requireValid(snapshot)
            ensureDirectory()
            val target = fileFor(snapshot.entryId)
            if (target.exists() || File(target.absolutePath + ".bak").exists()) {
                val existing = getLocked(snapshot.entryId)
                    ?: error("Existing outbox payload cannot be read")
                require(existing.batchDigest == snapshot.batchDigest &&
                    existing.envelopeSha256 == snapshot.envelopeSha256 &&
                    MessageDigest.isEqual(existing.envelope, snapshot.envelope)) {
                    "Outbox entry already contains different immutable bytes"
                }
                return@synchronized true
            }
            val clear = encodeClear(snapshot)
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
                require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
                cipher.updateAAD(aad(snapshot.entryId, snapshot.batchDigest, snapshot.envelopeSha256))
                val digestHeader = (snapshot.batchDigest + snapshot.envelopeSha256)
                    .toByteArray(StandardCharsets.US_ASCII)
                val encrypted = MAGIC + digestHeader + nonce + cipher.doFinal(clear)
                require(encrypted.size <= MAX_FILE_BYTES)
                val atomic = AtomicFile(target)
                val stream = atomic.startWrite()
                try {
                    stream.write(encrypted)
                    stream.fd.sync()
                    atomic.finishWrite(stream)
                } catch (failure: Exception) {
                    atomic.failWrite(stream)
                    throw failure
                }
                true
            } finally {
                clear.fill(0)
            }
        }.getOrDefault(false)
    }

    @Synchronized
    override fun get(entryId: String): OrionSyncOutboxPayload? = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        getLocked(entryId)?.detachedCopy()
    }

    private fun getLocked(entryId: String): OrionSyncOutboxPayload? {
        requireValidId(entryId)
        ensureDirectory()
        val target = fileFor(entryId)
        val backup = File(target.absolutePath + ".bak")
        if (!target.exists() && !backup.exists()) return null
        require(!Files.isSymbolicLink(target.toPath()) &&
            (!backup.exists() || !Files.isSymbolicLink(backup.toPath()))) {
            "Symlink in ORION sync outbox is forbidden"
        }
        val encrypted = AtomicFile(target).openRead().use { it.readBytes() }
        require(encrypted.size in (MAGIC.size + HEADER_BYTES + NONCE_BYTES + TAG_BYTES)..MAX_FILE_BYTES)
        require(encrypted.copyOfRange(0, MAGIC.size).contentEquals(MAGIC))
        val batchDigest = String(encrypted, MAGIC.size, DIGEST_BYTES, StandardCharsets.US_ASCII)
        val envelopeSha256 = String(
            encrypted, MAGIC.size + DIGEST_BYTES, DIGEST_BYTES, StandardCharsets.US_ASCII
        )
        require(batchDigest.matches(Regex("[a-f0-9]{64}")) &&
            envelopeSha256.matches(Regex("[a-f0-9]{64}")))
        val nonceOffset = MAGIC.size + HEADER_BYTES
        val nonce = encrypted.copyOfRange(nonceOffset, nonceOffset + NONCE_BYTES)
        val cipherText = encrypted.copyOfRange(nonceOffset + NONCE_BYTES, encrypted.size)
        val key = existingKey() ?: error("ORION sync outbox key is missing; recovery required")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad(entryId, batchDigest, envelopeSha256))
        val clear = cipher.doFinal(cipherText)
        try {
            val result = decodeClear(entryId, batchDigest, envelopeSha256, clear)
            requireValid(result)
            return result
        } finally {
            clear.fill(0)
        }
    }

    @Synchronized
    override fun remove(entryId: String): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        runCatching {
            requireValidId(entryId)
            ensureDirectory()
            val target = fileFor(entryId)
            if (!target.exists() && !File(target.absolutePath + ".bak").exists()) return@synchronized true
            val backup = File(target.absolutePath + ".bak")
            require(!Files.isSymbolicLink(target.toPath()) &&
                (!backup.exists() || !Files.isSymbolicLink(backup.toPath())))
            AtomicFile(target).delete()
            !target.exists() && !File(target.absolutePath + ".bak").exists()
        }.getOrDefault(false)
    }

    @Synchronized
    override fun listIds(): Set<String> = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        runCatching {
            ensureDirectory()
            directory.listFiles().orEmpty().mapNotNull { file ->
                val id = when {
                    file.name.endsWith("$SUFFIX.bak") -> file.name.removeSuffix("$SUFFIX.bak")
                    file.name.endsWith(SUFFIX) -> file.name.removeSuffix(SUFFIX)
                    else -> null
                }
                if (id != null) {
                    requireValidId(id)
                    require(!Files.isSymbolicLink(file.toPath()) &&
                        Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS))
                }
                id
            }.toSet()
        }.getOrElse { throw IllegalStateException("Impossible d'inventorier l'outbox ORION.", it) }
    }

    private fun ensureDirectory() {
        if (!directory.exists()) check(directory.mkdirs())
        require(!Files.isSymbolicLink(directory.toPath()) &&
            Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            "ORION sync outbox path is not a safe directory"
        }
        check(directory.setReadable(false, false) && directory.setWritable(false, false) &&
            directory.setExecutable(false, false) && directory.setReadable(true, true) &&
            directory.setWritable(true, true) && directory.setExecutable(true, true)) {
            "Unable to protect ORION sync outbox directory"
        }
    }

    private fun fileFor(id: String): File {
        requireValidId(id)
        return File(directory, id + SUFFIX)
    }

    private fun encodeClear(payload: OrionSyncOutboxPayload): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeInt(CLEAR_VERSION)
            out.writeUTF(payload.sessionId)
            out.writeLong(payload.sequence)
            out.writeUTF(payload.domain)
            out.writeInt(payload.envelope.size)
            out.write(payload.envelope)
        }
        return buffer.toByteArray()
    }

    private fun decodeClear(
        entryId: String,
        batchDigest: String,
        envelopeSha256: String,
        clear: ByteArray
    ): OrionSyncOutboxPayload {
        val input = DataInputStream(ByteArrayInputStream(clear))
        require(input.readInt() == CLEAR_VERSION)
        val sessionId = input.readUTF()
        val sequence = input.readLong()
        val domain = input.readUTF()
        val size = input.readInt()
        require(size in 1..MAX_ENVELOPE_BYTES && size == input.available())
        val envelope = ByteArray(size).also(input::readFully)
        require(input.available() == 0)
        return OrionSyncOutboxPayload(
            entryId, batchDigest, envelopeSha256, sessionId, sequence, domain, envelope
        )
    }

    private fun requireValid(payload: OrionSyncOutboxPayload) {
        requireValidId(payload.entryId)
        require(payload.envelope.isNotEmpty() && payload.envelope.size <= MAX_ENVELOPE_BYTES)
        require(payload.hasValidDigest()) { "Outbox payload digest mismatch" }
    }

    private fun requireValidId(id: String) {
        require(id.matches(ID_PATTERN)) { "Invalid ORION outbox entry ID" }
    }

    private fun aad(id: String, batchDigest: String, envelopeSha256: String): ByteArray =
        MAGIC + byteArrayOf(0) + id.toByteArray(StandardCharsets.US_ASCII) +
            byteArrayOf(0) + batchDigest.toByteArray(StandardCharsets.US_ASCII) +
            byteArrayOf(0) + envelopeSha256.toByteArray(StandardCharsets.US_ASCII)

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return store.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    companion object {
        private val random = SecureRandom()
        private val MAGIC = "ORION-SYNC-OUTBOX-AEAD-V1".toByteArray(StandardCharsets.US_ASCII)
        private const val DIRECTORY_NAME = "orion-sync-outbox"
        private const val SUFFIX = ".payload"
        private const val KEY_ALIAS = "orion.sync-outbox.aes256.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private const val DIGEST_BYTES = 64
        private const val HEADER_BYTES = DIGEST_BYTES * 2
        private const val MAX_ENVELOPE_BYTES = 6 * 1024 * 1024
        private const val CLEAR_VERSION = 1
        private const val MAX_METADATA_BYTES = 128
        private val MAX_FILE_BYTES = MAX_ENVELOPE_BYTES + MAX_METADATA_BYTES + HEADER_BYTES + MAGIC.size + NONCE_BYTES + TAG_BYTES
        private val ID_PATTERN = Regex("[A-Za-z0-9_.:-]{8,120}")
    }
}
