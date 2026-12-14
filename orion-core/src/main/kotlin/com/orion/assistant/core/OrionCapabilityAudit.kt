package com.orion.assistant.core

/** Minimal, privacy-preserving audit event; raw arguments and secrets are never stored. */
data class OrionCapabilityAuditEvent(
    val occurredAtEpochMillis: Long,
    val capabilityId: String,
    val phase: Phase,
    val argumentsSha256: String,
    val outcome: String
) {
    enum class Phase { STARTED, FINISHED, REJECTED }
}

fun interface OrionCapabilityAuditSink {
    /** Must durably append the event and return false on any persistence/verification failure. */
    fun append(event: OrionCapabilityAuditEvent): Boolean
}

/** Suitable only for tests or hosts that explicitly do not require durable auditing. */
internal object NoOpOrionCapabilityAuditSink : OrionCapabilityAuditSink {
    override fun append(event: OrionCapabilityAuditEvent): Boolean = true
}

/** Default for hosts that have not wired durable audit storage: deny execution. */
object UnavailableOrionCapabilityAuditSink : OrionCapabilityAuditSink {
    override fun append(event: OrionCapabilityAuditEvent): Boolean = false
}
