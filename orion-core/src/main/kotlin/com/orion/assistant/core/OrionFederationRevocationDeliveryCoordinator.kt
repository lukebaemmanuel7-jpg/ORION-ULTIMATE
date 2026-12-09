package com.orion.assistant.core

import java.net.URI

/**
 * Narrow transport boundary for signed federation-revocation delivery.
 *
 * Implementations MUST use HTTPS with hostname verification and the configured
 * trust policy. This interface deliberately contains no permissive HTTP fallback.
 */
fun interface OrionFederationRevocationTransport {
    fun exchange(endpoint: String, exactEventBytes: ByteArray): OrionFederationRevocationTransportResponse
}

data class OrionFederationRevocationTransportResponse(
    val httpStatus: Int,
    val contentType: String,
    val body: ByteArray
)

enum class OrionFederationRevocationDeliveryResult {
    ACKNOWLEDGED,
    RETRY_SCHEDULED,
    RETRY_EXHAUSTED,
    ACK_REJECTED,
    NOT_DUE,
    INVALID_ENDPOINT,
    RESPONDER_MISMATCH,
    OUTBOX_ERROR
}

/**
 * Blocking delivery coordinator. Run only on a background executor/WorkManager.
 * It never constructs or re-signs a revocation: retries send the exact bytes
 * already persisted in the encrypted outbox.
 */
class OrionFederationRevocationDeliveryCoordinator(
    private val outbox: OrionFederationRevocationOutbox,
    private val transport: OrionFederationRevocationTransport,
    private val ackVerifier: OrionFederationRevocationAckVerifier,
    private val localDeviceId: String,
    private val maxAckBytes: Int = OrionFederationRevocationAckJsonCodec.MAX_BYTES,
    private val retryDelaySeconds: Long = 60L
) {
    init {
        require(localDeviceId.matches(Regex("[A-Za-z0-9._-]{8,80}")))
        require(maxAckBytes in 1..OrionFederationRevocationAckJsonCodec.MAX_BYTES)
        require(retryDelaySeconds in 1L..OrionFederationRevocationOutbox.MAX_RETRY_DELAY_SECONDS)
    }

    fun deliver(
        eventId: String,
        pinnedResponder: OrionFederatedDevice,
        endpoint: String,
        nowEpochSeconds: Long
    ): OrionFederationRevocationDeliveryResult {
        if (nowEpochSeconds <= 0L) return OrionFederationRevocationDeliveryResult.OUTBOX_ERROR
        if (!pinnedResponder.isValid()) return OrionFederationRevocationDeliveryResult.RESPONDER_MISMATCH
        if (!isHttpsEndpoint(endpoint)) return OrionFederationRevocationDeliveryResult.INVALID_ENDPOINT

        val entry = outbox.snapshot().firstOrNull { it.eventId == eventId }
            ?: return OrionFederationRevocationDeliveryResult.OUTBOX_ERROR
        if (entry.responderDeviceId != pinnedResponder.deviceId)
            return OrionFederationRevocationDeliveryResult.RESPONDER_MISMATCH
        if (entry.state !in setOf(
                OrionFederationRevocationDeliveryState.PENDING,
                OrionFederationRevocationDeliveryState.IN_FLIGHT
            )) return OrionFederationRevocationDeliveryResult.OUTBOX_ERROR
        if (nowEpochSeconds < entry.nextAttemptAtEpochSeconds)
            return OrionFederationRevocationDeliveryResult.NOT_DUE

        // Claim and snapshot the immutable payload in one synchronized durable
        // operation. A second worker sees the lease and cannot duplicate the POST.
        val exactBytes = outbox.claimForDelivery(eventId, nowEpochSeconds)
            ?: return OrionFederationRevocationDeliveryResult.NOT_DUE

        val response = try {
            transport.exchange(endpoint, exactBytes.copyOf())
        } catch (_: Exception) {
            return scheduleRetry(eventId, nowEpochSeconds, "TRANSPORT_ERROR")
        }

        if (response.body.size > maxAckBytes)
            return scheduleRetry(eventId, nowEpochSeconds, "RESPONSE_TOO_LARGE")
        if (response.httpStatus != 200 ||
            response.contentType.substringBefore(';').trim().lowercase() !=
                "application/orion-revocation-ack+json" ||
            response.body.isEmpty()) {
            return scheduleRetry(eventId, nowEpochSeconds, "PROTOCOL_RESPONSE_ERROR")
        }

        val accepted = outbox.acceptAck(
            eventId = eventId,
            rawAck = response.body.copyOf(),
            responder = pinnedResponder,
            localDeviceId = localDeviceId,
            verifier = ackVerifier,
            nowEpochSeconds = nowEpochSeconds
        )
        return when (accepted) {
            OrionFederationRevocationOutboxResult.OK ->
                OrionFederationRevocationDeliveryResult.ACKNOWLEDGED
            OrionFederationRevocationOutboxResult.ACK_REJECTED ->
                OrionFederationRevocationDeliveryResult.ACK_REJECTED
            else -> OrionFederationRevocationDeliveryResult.OUTBOX_ERROR
        }
    }

    private fun scheduleRetry(
        eventId: String,
        nowEpochSeconds: Long,
        code: String
    ): OrionFederationRevocationDeliveryResult {
        val attempts = outbox.snapshot().firstOrNull { it.eventId == eventId }?.attempts
            ?: return OrionFederationRevocationDeliveryResult.OUTBOX_ERROR
        // Exponential backoff: 60s, 120s, 240s... capped at seven days.
        // Bound the shift and multiplication before computing to avoid overflow.
        val multiplier = 1L shl attempts.coerceIn(0, 20)
        val maximum = OrionFederationRevocationOutbox.MAX_RETRY_DELAY_SECONDS
        val delay = if (retryDelaySeconds > maximum / multiplier) maximum
            else minOf(maximum, retryDelaySeconds * multiplier)
        return when (outbox.scheduleRetry(eventId, nowEpochSeconds, delay, code)) {
            OrionFederationRevocationOutboxResult.OK ->
                if (outbox.snapshot().firstOrNull { it.eventId == eventId }?.state ==
                    OrionFederationRevocationDeliveryState.EXHAUSTED)
                    OrionFederationRevocationDeliveryResult.RETRY_EXHAUSTED
                else OrionFederationRevocationDeliveryResult.RETRY_SCHEDULED
            else -> OrionFederationRevocationDeliveryResult.OUTBOX_ERROR
        }
    }

    private fun isHttpsEndpoint(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null &&
            uri.fragment == null && uri.query == null &&
            uri.path == "/api/federation/revocations" &&
            (uri.port == -1 || uri.port in 1..65535)
    }.getOrDefault(false)
}
