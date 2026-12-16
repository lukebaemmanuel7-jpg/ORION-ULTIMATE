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
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Durable encrypted peer -> ACK-session ownership index.
 *
 * It deliberately lives beside (not inside) the replay window so V1 replay
 * ledgers remain readable. Legacy sessions without an owner are never guessed
 * or deleted during peer revocation.
 */
internal class AndroidKeystorePeerReplayIndex(context: Context) {
    private val file = AtomicFile(context.applicationContext.noBackupFilesDir.resolve(FILE_NAME))
    private val federationGate = AndroidOrionFederationGate(context)

    fun record(peerId: String, sessionId: String): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        if (!DEVICE_ID.matches(peerId) || !SESSION.matches(sessionId)) return@synchronized false
        runCatching {
            val state = read()
            val owner = state.entries.firstOrNull { sessionId in it.value }?.key
            require(owner == null || owner == peerId) { "Replay session is already bound to another peer." }
            val sessions = state.getOrPut(peerId) { sortedSetOf() }
            sessions.add(sessionId)
            require(state.size <= MAX_PEERS && state.values.sumOf { it.size } <= MAX_SESSIONS)
            write(state)
            true
        }.getOrDefault(false)
    }

    fun sessionsFor(peerId: String): Set<String>? = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        if (!DEVICE_ID.matches(peerId)) return@synchronized null
        runCatching { read()[peerId]?.toSet() ?: emptySet() }.getOrNull()
    }

    /** Remove ownership only after the corresponding replay windows were purged. */
    fun forget(peerId: String): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        if (!DEVICE_ID.matches(peerId)) return@synchronized false
        runCatching {
            val state = read()
            if (state.remove(peerId) != null) write(state)
            true
        }.getOrDefault(false)
    }

    private fun read(): MutableMap<String, MutableSet<String>> {
        val base = file.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        if (!base.exists() && !backup.exists()) {
            require(existingKey() == null) { "Peer replay index missing while its Keystore key exists." }
            return linkedMapOf()
        }
        require((!base.exists() || base.isFile) && !Files.isSymbolicLink(base.toPath()) &&
            (!backup.exists() || backup.isFile) && !Files.isSymbolicLink(backup.toPath()))
        val encrypted = file.readFully()
        require(encrypted.size in (MAGIC.size + NONCE_BYTES + TAG_BYTES + 4)..MAX_BYTES)
        val input = ByteArrayInputStream(encrypted)
        val magic = ByteArray(MAGIC.size).also { require(input.read(it) == it.size) }
        require(magic.contentEquals(MAGIC))
        val nonce = ByteArray(NONCE_BYTES).also { require(input.read(it) == it.size) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, existingKey() ?: error("Peer replay index key missing."),
            GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(MAGIC)
        val clear = cipher.doFinal(input.readBytes())
        try {
            val data = DataInputStream(ByteArrayInputStream(clear))
            val peers = data.readInt()
            require(peers in 0..MAX_PEERS)
            val result = linkedMapOf<String, MutableSet<String>>()
            repeat(peers) {
                val peer = data.readText(8, 80)
                require(DEVICE_ID.matches(peer) && peer !in result)
                val count = data.readInt()
                require(count in 1..MAX_SESSIONS)
                val sessions = sortedSetOf<String>()
                repeat(count) {
                    val session = data.readText(16, 64)
                    require(SESSION.matches(session) && sessions.add(session))
                }
                result[peer] = sessions
            }
            require(result.values.sumOf { it.size } <= MAX_SESSIONS && data.available() == 0)
            return result
        } finally { clear.fill(0) }
    }

    private fun write(state: Map<String, Set<String>>) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(state.size)
            state.toSortedMap().forEach { (peer, sessions) ->
                out.writeText(peer)
                out.writeInt(sessions.size)
                sessions.sorted().forEach { session -> out.writeText(session) }
            }
        }
        val clear = bytes.toByteArray()
        require(clear.size <= MAX_BYTES - MAGIC.size - NONCE_BYTES - TAG_BYTES)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
            cipher.updateAAD(MAGIC)
            val stream = file.startWrite()
            try {
                stream.write(MAGIC + nonce + cipher.doFinal(clear))
                stream.fd.sync()
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
        } finally { clear.fill(0) }
    }

    private fun DataOutputStream.writeText(value: String) {
        val raw = value.toByteArray(StandardCharsets.US_ASCII)
        require(raw.size in 1..80 && value.all { it.code in 0x21..0x7e })
        writeShort(raw.size); write(raw)
    }

    private fun DataInputStream.readText(min: Int, max: Int): String {
        val size = readUnsignedShort()
        require(size in min..max)
        val raw = ByteArray(size).also(::readFully)
        val value = String(raw, StandardCharsets.US_ASCII)
        require(value.toByteArray(StandardCharsets.US_ASCII).contentEquals(raw))
        return value
    }

    private fun existingKey(): SecretKey? =
        (KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.getKey(KEY_ALIAS, null) as? SecretKey)

    private fun key(): SecretKey = existingKey() ?: KeyGenerator.getInstance(
        KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE
    ).apply {
        init(KeyGenParameterSpec.Builder(KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build())
    }.generateKey()

    companion object {
        private val LOCK = Any()
        private val random = SecureRandom()
        private val MAGIC = "ORION-PEER-REPLAY-V1".toByteArray(StandardCharsets.US_ASCII)
        private const val FILE_NAME = "orion-sync-peer-replay-index.enc"
        private const val KEY_ALIAS = "orion.sync.peer-replay-index.aes256.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private val DEVICE_ID = Regex("[A-Za-z0-9._-]{8,80}")
        private val SESSION = Regex("[A-Za-z0-9-]{16,64}")
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private const val MAX_PEERS = 512
        private const val MAX_SESSIONS = 4096
        private const val MAX_BYTES = 512 * 1024
    }
}
