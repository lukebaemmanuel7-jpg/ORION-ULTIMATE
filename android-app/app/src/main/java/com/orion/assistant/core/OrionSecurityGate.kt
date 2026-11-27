package com.orion.assistant.core

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Authentification locale sans secret codé en dur.
 * Le secret maître n'est jamais enregistré en clair. Cette classe fournit
 * le verrou logique ; l'écran de configuration/validation doit l'appeler
 * avant d'autoriser des actions sensibles.
 */
class OrionSecurityGate(context: Context) {
    private val file = File(OrionStorageLayout(context).security, "master-auth.json")

    @Volatile
    var isAuthenticated: Boolean = false
        private set

    @Synchronized
    fun isConfigured(): Boolean = file.isFile

    /** Configuration initiale uniquement : aucun code secret par défaut. */
    @Synchronized
    fun configureMasterSecret(secret: CharArray): Boolean {
        if (secret.size < MIN_SECRET_LENGTH || file.exists()) {
            secret.fill('\u0000')
            return false
        }
        return try {
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val hash = derive(secret, salt)
            val payload = JSONObject()
                .put("version", 1)
                .put("iterations", ITERATIONS)
                .put("salt", salt.toHex())
                .put("hash", hash.toHex())

            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(payload.toString())
            if (!temp.renameTo(file)) {
                temp.delete()
                false
            } else {
                isAuthenticated = true
                true
            }
        } catch (_: Exception) {
            isAuthenticated = false
            false
        } finally {
            secret.fill('\u0000')
        }
    }

    @Synchronized
    fun verifyMasterSecret(candidate: CharArray): Boolean {
        if (!file.isFile) {
            candidate.fill('\u0000')
            return false
        }
        return try {
            val stored = JSONObject(file.readText())
            val salt = stored.getString("salt").hexToBytes()
            val expected = stored.getString("hash").hexToBytes()
            val iterations = stored.optInt("iterations", ITERATIONS)
                .coerceIn(MIN_ITERATIONS, MAX_ITERATIONS)
            val actual = derive(candidate, salt, iterations)
            val valid = MessageDigest.isEqual(expected, actual)
            isAuthenticated = valid
            valid
        } catch (_: Exception) {
            isAuthenticated = false
            false
        } finally {
            candidate.fill('\u0000')
        }
    }

    fun clearSession() {
        isAuthenticated = false
    }

    private fun derive(secret: CharArray, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(secret, salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray {
        require(length % 2 == 0)
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    companion object {
        private const val MIN_SECRET_LENGTH = 8
        private const val SALT_BYTES = 16
        private const val KEY_BITS = 256
        private const val ITERATIONS = 120_000
        private const val MIN_ITERATIONS = 80_000
        private const val MAX_ITERATIONS = 300_000
    }
}
