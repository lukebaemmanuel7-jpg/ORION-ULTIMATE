package com.orion.assistant

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small encrypted preference store for ORION settings.
 *
 * Values are authenticated with AES-256-GCM and a non-exportable Android
 * Keystore key. The file is replaced atomically; malformed or unauthenticated
 * data fails closed instead of silently returning defaults.
 */
class AndroidEncryptedOrionPreferences(private val file: File) : OrionBridgeTrustPreferences {
    private val lock = GLOBAL_LOCK
    private val random = SecureRandom()

    override fun getString(name: String, defaultValue: String?): String? = synchronized(lock) {
        requireValidName(name)
        if (!file.isFile) return@synchronized defaultValue
        val values = decode(decrypt(readEnvelope()))
        values[name] ?: defaultValue
    }

    fun putString(name: String, value: String) = synchronized(lock) {
        requireValidName(name)
        val values = if (file.isFile) decode(decrypt(readEnvelope())) else linkedMapOf()
        values[name] = value
        persist(values)
    }

    override fun putStrings(updates: Map<String, String>) = synchronized(lock) {
        require(updates.isNotEmpty() && updates.size <= 16)
        updates.keys.forEach(::requireValidName)
        val values = if (file.isFile) decode(decrypt(readEnvelope())) else linkedMapOf()
        values.putAll(updates)
        persist(values)
    }


    fun getBoolean(name: String, defaultValue: Boolean = false): Boolean =
        getString(name)?.let { value ->
            when (value) {
                BOOLEAN_TRUE -> true
                BOOLEAN_FALSE -> false
                else -> throw IllegalStateException("Encrypted boolean preference is malformed: $name")
            }
        } ?: defaultValue

    fun putBoolean(name: String, value: Boolean) =
        putString(name, if (value) BOOLEAN_TRUE else BOOLEAN_FALSE)

    fun remove(name: String) = synchronized(lock) {
        requireValidName(name)
        if (!file.isFile) return@synchronized
        val values = decode(decrypt(readEnvelope()))
        values.remove(name)
        persist(values)
    }

    override fun removeStrings(names: Set<String>) = synchronized(lock) {
        require(names.isNotEmpty() && names.size <= 16)
        names.forEach(::requireValidName)
        if (!file.isFile) return@synchronized
        val values = decode(decrypt(readEnvelope()))
        names.forEach { values.remove(it) }
        persist(values)
    }


    private fun persist(values: Map<String, String>) {
        val payload = values.entries.sortedBy { it.key }.joinToString("\n") {
            encode(it.key) + "\t" + encode(it.value)
        }.toByteArray(StandardCharsets.UTF_8)
        require(payload.size <= MAX_PLAINTEXT_BYTES) { "Encrypted preferences payload exceeds the size limit." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
        cipher.updateAAD(AAD)
        val sealed = cipher.doFinal(payload)
        val envelope = ByteBuffer.allocate(MAGIC.size + nonce.size + sealed.size)
            .put(MAGIC).put(nonce).put(sealed).array()
        require(envelope.size <= MAX_ENCRYPTED_FILE_BYTES) { "Encrypted preferences file exceeds the size limit." }
        val parent = file.parentFile ?: error("Encrypted preferences directory is missing.")
        require(parent.mkdirs() || parent.isDirectory) { "Cannot create encrypted preferences directory." }
        val temporary = File(parent, file.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(envelope)
                output.fd.sync()
            }
            // Never downgrade to a non-atomic replacement: if the filesystem cannot
            // guarantee an atomic swap, fail closed and preserve the previous file.
            Files.move(
                temporary.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } finally {
            temporary.delete()
        }
    }

    private fun readEnvelope(): ByteArray {
        require(file.isFile && file.length() in MIN_ENCRYPTED_FILE_BYTES..MAX_ENCRYPTED_FILE_BYTES.toLong()) {
            "Encrypted preferences file is missing, empty, or too large."
        }
        return file.readBytes()
    }

    private fun decrypt(envelope: ByteArray): String {
        require(envelope.size >= MAGIC.size + NONCE_BYTES + TAG_BYTES) { "Encrypted preferences are truncated." }
        val buffer = ByteBuffer.wrap(envelope)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        require(magic.contentEquals(MAGIC)) { "Unknown encrypted preferences format." }
        val nonce = ByteArray(NONCE_BYTES).also(buffer::get)
        val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(AAD)
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun decode(text: String): MutableMap<String, String> =
        text.lineSequence().filter { it.isNotBlank() }.associate { line ->
            val fields = line.split('\t')
            require(fields.size == 2) { "Malformed encrypted preference entry." }
            decodeField(fields[0]) to decodeField(fields[1])
        }.toMutableMap()

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decodeField(value: String): String =
        String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun requireValidName(name: String) {
        require(name.isNotBlank() && name.length <= 128 && '\n' !in name && '\t' !in name)
    }

    private companion object {
        val GLOBAL_LOCK = Any()
        const val KEY_ALIAS = "orion.preferences.aes256.v1"
        const val BOOLEAN_TRUE = "@orion:boolean:true"
        const val BOOLEAN_FALSE = "@orion:boolean:false"
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
        const val TAG_BYTES = TAG_BITS / 8
        const val MAX_ENCRYPTED_FILE_BYTES = 1_048_576
        const val MAX_PLAINTEXT_BYTES = 1_048_448
        const val MIN_ENCRYPTED_FILE_BYTES = 1
        val MAGIC = "ORIONPREF1".toByteArray(StandardCharsets.US_ASCII)
        val AAD = "ORION-ENCRYPTED-PREFERENCES-v1".toByteArray(StandardCharsets.UTF_8)
    }
}
