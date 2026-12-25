package com.orion.assistant

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.orion.assistant.core.OrionGitHubApprovalVerifier
import com.orion.assistant.core.OrionGitHubAuditEntry
import com.orion.assistant.core.OrionGitHubAuditSink
import com.orion.assistant.core.OrionGitHubRequest
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores a GitHub credential encrypted with an Android Keystore AES-GCM key.
 *
 * The token is never written in plaintext to disk or returned by a UI-facing
 * getter. Provisioning/revocation must be exposed only through a trusted
 * settings surface; never call storeAccessToken from model/task code.
 */
class AndroidKeystoreGitHubCredentialProvider(context: Context) : OrionGitHubCredentialProvider {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun storeAccessToken(token: String) {
        require(token.isNotBlank() && token.length <= 512)
        require(!token.contains('\n') && !token.contains('\r'))
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, nonce))
        val ciphertext = cipher.doFinal(token.toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.encodeToString(nonce + ciphertext, Base64.NO_WRAP)
        check(prefs.edit().putString(TOKEN_KEY, encoded).commit()) { "credential_persistence_failed" }
    }

    override fun accessToken(): String? {
        val encoded = prefs.getString(TOKEN_KEY, null) ?: return null
        return try {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            require(bytes.size > 12)
            val nonce = bytes.copyOfRange(0, 12)
            val ciphertext = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, nonce))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
                .takeIf { it.isNotBlank() && it.length <= 512 }
        } catch (_: Exception) {
            // Fail closed. Do not return corrupt data or expose crypto details.
            null
        }
    }

    fun revoke() {
        check(prefs.edit().remove(TOKEN_KEY).commit()) { "credential_revocation_persistence_failed" }
        // Keep the Keystore key: removing it would make any concurrent read fail.
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS = "orion_github_secure_credentials"
        const val TOKEN_KEY = "encrypted_github_access_token"
        const val KEY_ALIAS = "orion.github.token.aesgcm.v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * Single-use approval records. issueAfterHumanConfirmation must be called only
 * by a trusted UI action after showing the exact operation and receiving an
 * explicit user confirmation. The verifier consumes an approval before
 * comparing it, preventing replay even after a mismatched attempt.
 */
class AndroidHumanGitHubApprovalStore(context: Context) : OrionGitHubApprovalVerifier {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * The store owns the confirmation dialog. Callers cannot mint an approval
     * by passing a boolean; the one-shot approval is created only from the
     * positive-button callback after the exact operation summary is displayed.
     */
    fun confirmAndIssue(
        activity: Activity,
        request: OrionGitHubRequest,
        summary: String,
        onConfirmed: (String?) -> Unit,
        onCancelled: () -> Unit = {}
    ) {
        require(request.approvalId.isNullOrBlank()) { "request_must_not_contain_existing_approval" }
        if (activity.isFinishing || activity.isDestroyed) {
            onCancelled()
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("Vérification obligatoire")
            .setMessage(summary)
            .setNegativeButton("Annuler") { _, _ -> onCancelled() }
            .setPositiveButton("Confirmer et exécuter") { _, _ ->
                val needsApproval = request.operation in setOf(
                    com.orion.assistant.core.OrionGitHubOperation.REPLACE_FILE_AND_COMMIT,
                    com.orion.assistant.core.OrionGitHubOperation.CREATE_BRANCH,
                    com.orion.assistant.core.OrionGitHubOperation.OPEN_PULL_REQUEST
                )
                val approvalId = if (needsApproval) runCatching { createApproval(request) }.getOrNull() else null
                if (needsApproval && approvalId == null) onCancelled() else onConfirmed(approvalId)
            }
            .show()
    }

    @Synchronized
    private fun createApproval(request: OrionGitHubRequest): String {
        val approvalId = ByteArray(24).also(SecureRandom()::nextBytes)
            .let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }
        val record = JSONObject()
            .put("fingerprint", fingerprint(request))
            .put("expiresAt", System.currentTimeMillis() + APPROVAL_TTL_MS)
        check(prefs.edit().putString(approvalId, record.toString()).commit()) {
            "approval_persistence_failed"
        }
        return approvalId
    }

    @Synchronized
    override fun isApproved(approvalId: String, request: OrionGitHubRequest): Boolean {
        if (approvalId.isBlank() || approvalId.length > 128) return false
        val raw = prefs.getString(approvalId, null) ?: return false
        // Consume first, regardless of match or expiry: approvals are one-shot.
        if (!prefs.edit().remove(approvalId).commit()) return false
        return try {
            val record = JSONObject(raw)
            record.optLong("expiresAt", 0L) >= System.currentTimeMillis() &&
                record.optString("fingerprint") == fingerprint(request.copy(approvalId = null))
        } catch (_: Exception) {
            false
        }
    }

    private fun fingerprint(request: OrionGitHubRequest): String {
        val canonical = JSONObject()
            .put("runId", request.runId)
            .put("agentId", request.agentId)
            .put("operation", request.operation.name)
            .put("branch", request.branch)
            .put("path", request.path ?: JSONObject.NULL)
            .put("patch", request.patch ?: JSONObject.NULL)
            .put("title", request.title ?: JSONObject.NULL)
            .put("body", request.body ?: JSONObject.NULL)
            .toString()
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val PREFS = "orion_github_human_approvals"
        const val APPROVAL_TTL_MS = 5 * 60 * 1000L
    }
}

/**
 * App-private JSONL audit sink. Each entry is synchronously appended and
 * fsynced. It records metadata only; it is not a remote or tamper-proof ledger.
 */
class AndroidFileGitHubAuditSink(context: Context) : OrionGitHubAuditSink {
    private val file = File(context.applicationContext.filesDir, "orion-github-audit.jsonl")

    @Synchronized
    override fun append(entry: OrionGitHubAuditEntry): Boolean = try {
        val json = JSONObject()
            .put("runId", entry.runId)
            .put("agentId", entry.agentId)
            .put("operation", entry.operation.name)
            .put("branch", entry.branch)
            .put("path", entry.path ?: JSONObject.NULL)
            .put("approvalId", entry.approvalId ?: JSONObject.NULL)
            .put("allowed", entry.allowed)
            .put("resultCode", entry.resultCode)
            .put("timestampEpochMillis", entry.timestampEpochMillis)
        val bytes = (json.toString() + "\n").toByteArray(StandardCharsets.UTF_8)
        // Fail closed at 1 MiB. Never delete or rotate historical evidence implicitly.
        if (file.length() + bytes.size > MAX_AUDIT_BYTES) {
            false
        } else {
            FileOutputStream(file, true).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            true
        }
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val MAX_AUDIT_BYTES = 1_048_576L
    }
}
