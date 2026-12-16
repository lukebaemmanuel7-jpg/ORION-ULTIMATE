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
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Durable Android replay sequence store. The entire bounded session map is
 * AES-256-GCM encrypted with an Android Keystore key and atomically replaced.
 * Corrupt/unavailable state fails closed; it is never reset to an empty map.
 */
class AndroidKeystoreReplaySequenceStore(context: Context) : OrionReplaySequenceStore {
    private val file = AtomicFile(context.applicationContext.noBackupFilesDir.resolve(FILE_NAME))
    private val federationGate = AndroidOrionFederationGate(context)

    override fun acceptIfFresh(sessionId: String, sequence: Long, maxFutureGap: Long): Boolean {
        if (!SESSION.matches(sessionId) || sequence < 0L || maxFutureGap !in 1L..1024L) return false
        synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
            return try {
                val current = readState()
                val previous = current[sessionId]
                val accepted = when {
                    previous == null -> sequence < maxFutureGap
                    else -> sequence > previous && sequence - previous <= maxFutureGap
                }
                if (!accepted) return false
                if (previous == null && current.size >= MAX_SESSIONS) return false
                current[sessionId] = sequence
                writeState(current)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun readState(): MutableMap<String, Long> {
        val base = file.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        if (!base.exists() && !backup.exists()) {
            require(existingKey() == null) { "État anti-rejeu absent alors que sa clé Keystore existe." }
            return mutableMapOf()
        }
        require((!base.exists() || base.isFile) && !Files.isSymbolicLink(base.toPath()) &&
            (!backup.exists() || backup.isFile) && !Files.isSymbolicLink(backup.toPath())) {
            "Fichier anti-rejeu non sûr."
        }
        val encrypted = file.readFully()
        require(encrypted.size in (MAGIC.size + NONCE_BYTES + TAG_BYTES + 4)..MAX_FILE_BYTES)
        val input = ByteArrayInputStream(encrypted)
        val header = ByteArray(MAGIC.size).also { require(input.read(it) == it.size) }
        require(header.contentEquals(MAGIC))
        val nonce = ByteArray(NONCE_BYTES).also { require(input.read(it) == it.size) }
        val ciphertext = input.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(MAGIC)
        val clear = cipher.doFinal(ciphertext)
        try {
            val data = DataInputStream(ByteArrayInputStream(clear))
            val count = data.readInt()
            require(count in 0..MAX_SESSIONS)
            val result = linkedMapOf<String, Long>()
            repeat(count) {
                val length = data.readUnsignedShort()
                require(length in 16..64)
                val bytes = ByteArray(length).also(data::readFully)
                val session = String(bytes, StandardCharsets.US_ASCII)
                require(SESSION.matches(session) && session.toByteArray(StandardCharsets.US_ASCII).contentEquals(bytes))
                val highest = data.readLong()
                require(highest >= 0L && session !in result)
                result[session] = highest
            }
            require(data.available() == 0)
            return result
        } finally {
            clear.fill(0)
        }
    }

    private fun writeState(state: Map<String, Long>) {
        require(state.size <= MAX_SESSIONS)
        val clearBytes = ByteArrayOutputStream()
        DataOutputStream(clearBytes).use { output ->
            output.writeInt(state.size)
            state.toSortedMap().forEach { (session, highest) ->
                require(SESSION.matches(session) && highest >= 0L)
                val bytes = session.toByteArray(StandardCharsets.US_ASCII)
                output.writeShort(bytes.size)
                output.write(bytes)
                output.writeLong(highest)
            }
        }
        val clear = clearBytes.toByteArray()
        require(clear.size <= MAX_FILE_BYTES)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
            cipher.updateAAD(MAGIC)
            val ciphertext = cipher.doFinal(clear)
            val stream = file.startWrite()
            try {
                stream.write(MAGIC)
                stream.write(nonce)
                stream.write(ciphertext)
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
        } finally {
            clear.fill(0)
        }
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
        private val random = java.security.SecureRandom()
        private val MAGIC = "ORION-RPLY1".toByteArray(StandardCharsets.US_ASCII)
        private val SESSION = Regex("[A-Za-z0-9-]{16,64}")
        private const val FILE_NAME = "orion-sync-replay.enc"
        private const val KEY_ALIAS = "orion.sync.replay.aes256.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private const val MAX_SESSIONS = 4096
        private const val MAX_FILE_BYTES = 512 * 1024
    }
}
