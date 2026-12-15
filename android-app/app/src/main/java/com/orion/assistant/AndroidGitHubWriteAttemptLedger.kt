package com.orion.assistant

import android.content.Context
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Durable fail-closed ledger for repository writes.
 *
 * STARTED is persisted before the network request. If the process dies or the
 * response is lost, the key remains in STARTED and a retry is refused until a
 * human reconciles the GitHub state. Completed keys replay the stored result
 * without issuing another write.
 */
enum class OrionGitHubWriteAttemptState {
    STARTED,
    ALREADY_COMPLETED,
    OUTCOME_UNKNOWN,
    KEY_CONFLICT,
    STORAGE_UNAVAILABLE,
    CAPACITY_REACHED
}

data class OrionGitHubWriteAttemptDecision(
    val state: OrionGitHubWriteAttemptState,
    val reference: String? = null
)

interface OrionGitHubWriteAttemptLedger {
    fun begin(idempotencyKey: String, requestFingerprint: String): OrionGitHubWriteAttemptDecision
    fun complete(idempotencyKey: String, requestFingerprint: String, reference: String): Boolean
}

class AndroidGitHubWriteAttemptLedger(context: Context) : OrionGitHubWriteAttemptLedger {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    override fun begin(
        idempotencyKey: String,
        requestFingerprint: String
    ): OrionGitHubWriteAttemptDecision {
        if (idempotencyKey.isBlank() || requestFingerprint.isBlank()) {
            return OrionGitHubWriteAttemptDecision(OrionGitHubWriteAttemptState.KEY_CONFLICT)
        }
        val key = storageKey(idempotencyKey)
        val existing = prefs.getString(key, null)
        if (existing != null) {
            return try {
                val record = JSONObject(existing)
                if (record.optString("fingerprint") != requestFingerprint) {
                    OrionGitHubWriteAttemptDecision(OrionGitHubWriteAttemptState.KEY_CONFLICT)
                } else if (record.optString("state") == COMPLETED) {
                    val reference = record.optString("reference").takeIf { it.startsWith("https://github.com/") }
                    if (reference == null) OrionGitHubWriteAttemptDecision(OrionGitHubWriteAttemptState.OUTCOME_UNKNOWN)
                    else OrionGitHubWriteAttemptDecision(OrionGitHubWriteAttemptState.ALREADY_COMPLETED, reference)
                } else {
                    OrionGitHubWriteAttemptDecision(OrionGitHubWriteAttemptState.OUTCOME_UNKNOWN)
                }
            } catch (_: Exception) {
                OrionGitHubWriteAttemptDecision(OrionGitHubWriteAttemptState.OUTCOME_UNKNOWN)
            }
        }

        val count = prefs.all.keys.count { it.startsWith(ENTRY_PREFIX) }
        if (count >= MAX_ENTRIES) {
            return OrionGitHubWriteAttemptDecision(OrionGitHubWriteAttemptState.CAPACITY_REACHED)
        }
        val record = JSONObject()
            .put("fingerprint", requestFingerprint)
            .put("state", STARTED)
            .put("createdAt", System.currentTimeMillis())
        val saved = prefs.edit().putString(key, record.toString()).commit()
        return if (saved) OrionGitHubWriteAttemptDecision(OrionGitHubWriteAttemptState.STARTED)
        else OrionGitHubWriteAttemptDecision(OrionGitHubWriteAttemptState.STORAGE_UNAVAILABLE)
    }

    @Synchronized
    override fun complete(
        idempotencyKey: String,
        requestFingerprint: String,
        reference: String
    ): Boolean {
        if (!reference.startsWith("https://github.com/") || reference.length > 512) return false
        val key = storageKey(idempotencyKey)
        val raw = prefs.getString(key, null) ?: return false
        return try {
            val record = JSONObject(raw)
            if (record.optString("fingerprint") != requestFingerprint ||
                record.optString("state") != STARTED
            ) return false
            record.put("state", COMPLETED)
                .put("reference", reference)
                .put("completedAt", System.currentTimeMillis())
            prefs.edit().putString(key, record.toString()).commit()
        } catch (_: Exception) {
            false
        }
    }

    private fun storageKey(value: String): String =
        ENTRY_PREFIX + MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val PREFS = "orion_github_write_attempt_ledger"
        const val ENTRY_PREFIX = "attempt_"
        const val STARTED = "STARTED"
        const val COMPLETED = "COMPLETED"
        const val MAX_ENTRIES = 256
    }
}
