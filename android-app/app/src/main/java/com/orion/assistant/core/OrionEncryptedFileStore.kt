package com.orion.assistant.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Stockage de fichiers chiffrés AES-256-GCM avec clé non exportable Android Keystore.
 * Les anciens fichiers JSON/TXT en clair sont lus puis migrés sans effacer l'original
 * si le chiffrement échoue.
 */
class OrionEncryptedFileStore(
    context: Context,
    private val keyAlias: String = "orion.data.aes256.v1"
) {
    private val app = context.applicationContext

    fun readText(file: File): String {
        if (!file.isFile) return ""
        val bytes = file.readBytes()
        if (hasMagic(bytes)) {
            require(bytes.size > MAGIC.size + IV_BYTES) { "Fichier ORION chiffré incomplet." }
            val iv = bytes.copyOfRange(MAGIC.size, MAGIC.size + IV_BYTES)
            val encrypted = bytes.copyOfRange(MAGIC.size + IV_BYTES, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
            return String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }
        val legacy = String(bytes, Charsets.UTF_8)
        // Migration opportuniste : l'ancien contenu reste intact si l'écriture échoue.
        runCatching { writeText(file, legacy) }
        return legacy
    }

    fun writeText(file: File, clearText: String) {
        file.parentFile?.mkdirs()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(clearText.toByteArray(Charsets.UTF_8))
        val payload = MAGIC + cipher.iv + encrypted
        val temp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temp, false).use { output ->
            output.write(payload)
            output.fd.sync()
        }
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (error: Exception) {
                temp.delete()
                throw error
            }
        }
    }

    private fun hasMagic(bytes: ByteArray): Boolean =
        bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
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
        private val MAGIC = "ORION_AES_GCM_1\n".toByteArray(Charsets.US_ASCII)
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
    }
}
