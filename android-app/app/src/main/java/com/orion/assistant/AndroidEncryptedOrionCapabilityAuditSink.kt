package com.orion.assistant

import com.orion.assistant.core.OrionCapabilityAuditEvent
import com.orion.assistant.core.OrionCapabilityAuditSink
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Append-only bounded capability audit journal backed by the existing
 * AES-GCM/Android-Keystore encrypted preferences file. Never stores raw args.
 * When the journal reaches its limit or read-back fails, new actions are denied.
 */
class AndroidEncryptedOrionCapabilityAuditSink(
    private val preferences: AndroidEncryptedOrionPreferences
) : OrionCapabilityAuditSink {
    override fun append(event: OrionCapabilityAuditEvent): Boolean = synchronized(LOCK) {
        try {
            require(event.capabilityId.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
            require(event.argumentsSha256.matches(Regex("[a-f0-9]{64}")))
            require(event.outcome.isNotBlank() && event.outcome.length <= 128)
            val current = preferences.getString(PREFERENCE_KEY, "") ?: ""
            val rows = if (current.isBlank()) emptyList() else current.split('\n')
            if (rows.size >= MAX_EVENTS) return@synchronized false
            val row = listOf(
                event.occurredAtEpochMillis.toString(),
                event.capabilityId,
                event.phase.name,
                event.argumentsSha256,
                event.outcome
            ).joinToString("\t") { encode(it) }
            val updated = (rows + row).joinToString("\n")
            if (updated.toByteArray(StandardCharsets.UTF_8).size > MAX_BYTES) {
                return@synchronized false
            }
            preferences.putString(PREFERENCE_KEY, updated)
            preferences.getString(PREFERENCE_KEY, null) == updated
        } catch (_: Exception) {
            false
        }
    }

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private companion object {
        val LOCK = Any()
        const val PREFERENCE_KEY = "capability_audit_journal_v1"
        const val MAX_EVENTS = 4_096
        const val MAX_BYTES = 524_288
    }
}
