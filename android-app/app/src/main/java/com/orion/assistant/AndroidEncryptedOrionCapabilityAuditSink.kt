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

    /** Returns validated events in append order. Corrupt rows fail closed. */
    fun readAll(): List<OrionCapabilityAuditEvent> = synchronized(LOCK) {
        val current = preferences.getString(PREFERENCE_KEY, "") ?: ""
        if (current.isBlank()) return@synchronized emptyList()
        val rows = current.split('\n')
        require(rows.size <= MAX_EVENTS) { "Audit journal event limit exceeded." }
        rows.map { row ->
            val fields = row.split('\t')
            require(fields.size == 5) { "Malformed audit journal row." }
            val decoded = fields.map(::decode)
            val timestamp = decoded[0].toLongOrNull()
                ?: throw IllegalStateException("Malformed audit timestamp.")
            val phase = OrionCapabilityAuditEvent.Phase.valueOf(decoded[2])
            require(decoded[1].matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
            require(decoded[3].matches(Regex("[a-f0-9]{64}")))
            require(decoded[4].isNotBlank() && decoded[4].length <= 128)
            OrionCapabilityAuditEvent(timestamp, decoded[1], phase, decoded[3], decoded[4])
        }
    }

    /** Privacy-preserving CSV export; raw arguments are never present in the journal. */
    fun exportCsv(): String = buildString {
        append("occurred_at_epoch_ms,capability_id,phase,arguments_sha256,outcome\n")
        readAll().forEach { event ->
            val values = listOf(
                event.occurredAtEpochMillis.toString(),
                event.capabilityId,
                event.phase.name,
                event.argumentsSha256,
                event.outcome
            )
            append(values.joinToString(",") { csv(it) })
            append('\n')
        }
    }

    /** Prevent spreadsheet formula execution when exported audit data is opened as CSV. */
    private fun csv(value: String): String {
        val formulaPrefixes = setOf('=', '+', '-', '@', '\t', '\r', '\n')
        val firstMeaningful = value.trimStart().firstOrNull()
        val safeValue = if (value.firstOrNull() in formulaPrefixes || firstMeaningful in formulaPrefixes) {
            "'$value"
        } else value
        return "\"" + safeValue.replace("\"", "\"\"") + "\""
    }

    private fun decode(value: String): String =
        String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)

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
