package com.orion.assistant.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keystore-encrypted replay ledger for signed ACKs. Exact retransmissions are
 * idempotent; a different signed ACK reusing a sequence is rejected. The bounded
 * fingerprint window lets an outbox recover if the process died after replay
 * acceptance but before its ACK journal transition was committed.
 */
class AndroidKeystoreAuthenticatedReplayStore(context: Context) : OrionAuthenticatedReplayStore {
    private val file = AtomicFile(context.applicationContext.noBackupFilesDir.resolve(FILE_NAME))
    private val federationGate = AndroidOrionFederationGate(context)

    override fun acceptAuthenticated(
        sessionId: String,
        sequence: Long,
        fingerprintSha256: String
    ): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        if (!SESSION.matches(sessionId) || sequence < 0L ||
            !HASH.matches(fingerprintSha256)) return@synchronized false
        runCatching {
            val state = readState()
            val known = state[sessionId]
            if (known != null) {
                known[sequence]?.let { existing ->
                    return@synchronized MessageDigest.isEqual(
                        existing.toByteArray(StandardCharsets.US_ASCII),
                        fingerprintSha256.toByteArray(StandardCharsets.US_ASCII)
                    )
                }
                val highest = known.keys.maxOrNull() ?: error("Empty replay session")
                require(sequence > highest && sequence - highest <= MAX_FUTURE_GAP)
                known[sequence] = fingerprintSha256
                known.keys.filter { it < sequence - WINDOW_SIZE + 1 }.forEach { known.remove(it) }
            } else {
                require(state.size < MAX_SESSIONS && sequence < MAX_FUTURE_GAP)
                state[sessionId] = linkedMapOf(sequence to fingerprintSha256)
            }
            require(state.values.sumOf { it.size } <= MAX_FINGERPRINTS)
            writeState(state)
            true
        }.getOrDefault(false)
    }

    /**
     * Remove replay windows belonging to sessions found in the revoked peer's
     * durable outbox. This is storage hygiene; authorization is enforced by the
     * trust registry before every transfer and ACK acceptance.
     */
    fun invalidateSessions(sessionIds: Set<String>): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        if (sessionIds.isEmpty()) return@synchronized true
        if (sessionIds.any { !SESSION.matches(it) }) return@synchronized false
        runCatching {
            val state = readState()
            val changed = sessionIds.map { state.remove(it) != null }.any { it }
            if (changed) writeState(state)
            true
        }.getOrDefault(false)
    }

    private fun readState(): MutableMap<String, MutableMap<Long, String>> {
        val base = file.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        if (!base.exists() && !backup.exists()) {
            require(existingKey() == null) { "ACK replay file missing while its Keystore key exists" }
            return linkedMapOf()
        }
        require((!base.exists() || base.isFile) && !Files.isSymbolicLink(base.toPath()) &&
            (!backup.exists() || backup.isFile) && !Files.isSymbolicLink(backup.toPath()))
        val encrypted = file.readFully()
        require(encrypted.size in (MAGIC.size + NONCE_BYTES + TAG_BYTES + 4)..MAX_FILE_BYTES)
        val input = ByteArrayInputStream(encrypted)
        val magic = ByteArray(MAGIC.size).also { require(input.read(it) == it.size) }
        require(magic.contentEquals(MAGIC))
        val nonce = ByteArray(NONCE_BYTES).also { require(input.read(it) == it.size) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val key = existingKey() ?: error("ACK replay key missing; recovery required")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(MAGIC)
        val clear = cipher.doFinal(input.readBytes())
        try {
            val data = DataInputStream(ByteArrayInputStream(clear))
            val sessions = data.readInt()
            require(sessions in 0..MAX_SESSIONS)
            val result = linkedMapOf<String, MutableMap<Long, String>>()
            var total = 0
            repeat(sessions) {
                val session = data.readAscii(16, 64)
                require(SESSION.matches(session) && session !in result)
                val count = data.readInt()
                require(count in 1..WINDOW_SIZE)
                val fingerprints = linkedMapOf<Long, String>()
                repeat(count) {
                    val seq = data.readLong()
                    val digest = data.readAscii(64, 64)
                    require(seq >= 0L && HASH.matches(digest) && seq !in fingerprints)
                    fingerprints[seq] = digest
                }
                require(fingerprints.keys.toList() == fingerprints.keys.sorted())
                require(fingerprints.keys.last() - fingerprints.keys.first() < WINDOW_SIZE)
                result[session] = fingerprints
                total += count
            }
            require(total <= MAX_FINGERPRINTS && data.available() == 0)
            return result
        } finally {
            clear.fill(0)
        }
    }

    private fun writeState(state: Map<String, Map<Long, String>>) {
        require(state.size <= MAX_SESSIONS && state.values.sumOf { it.size } <= MAX_FINGERPRINTS)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeInt(state.size)
            state.toSortedMap().forEach { (session, entries) ->
                require(SESSION.matches(session) && entries.isNotEmpty() && entries.size <= WINDOW_SIZE)
                out.writeAscii(session)
                out.writeInt(entries.size)
                entries.toSortedMap().forEach { (sequence, fingerprint) ->
                    require(sequence >= 0L && HASH.matches(fingerprint))
                    out.writeLong(sequence)
                    out.writeAscii(fingerprint)
                }
            }
        }
        val clear = buffer.toByteArray()
        require(clear.size <= MAX_FILE_BYTES - MAGIC.size - NONCE_BYTES - TAG_BYTES)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
            cipher.updateAAD(MAGIC)
            val encrypted = MAGIC + nonce + cipher.doFinal(clear)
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

    private fun DataOutputStream.writeAscii(value: String) {
        val bytes = value.toByteArray(StandardCharsets.US_ASCII)
        require(bytes.size in 1..64 && value.all { it.code in 0x21..0x7e })
        writeShort(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.readAscii(min: Int, max: Int): String {
        val length = readUnsignedShort()
        require(length in min..max)
        val bytes = ByteArray(length).also(::readFully)
        val value = String(bytes, StandardCharsets.US_ASCII)
        require(value.toByteArray(StandardCharsets.US_ASCII).contentEquals(bytes))
        return value
    }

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
        private val LOCK = Any()
        private val random = SecureRandom()
        private val MAGIC = "ORION-ACK-REPLAY-V1".toByteArray(StandardCharsets.US_ASCII)
        private const val FILE_NAME = "orion-sync-ack-replay.enc"
        private const val KEY_ALIAS = "orion.sync.ack-replay.aes256.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private val SESSION = Regex("[A-Za-z0-9-]{16,64}")
        private val HASH = Regex("[a-f0-9]{64}")
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private const val MAX_SESSIONS = 4096
        private const val MAX_FINGERPRINTS = 8192
        private const val WINDOW_SIZE = 64
        private const val MAX_FUTURE_GAP = 64L
        private const val MAX_FILE_BYTES = 1024 * 1024
    }
}
