package com.orion.assistant

import android.app.Activity
import android.os.Looper
import com.orion.assistant.core.AndroidOrionFederationIdentityService
import com.orion.assistant.core.OrionFederatedDevice
import com.orion.assistant.core.OrionFederationRevocationDeliveryResult
import com.orion.assistant.core.OrionFederationRevocationDeliveryState
import java.time.Instant
import javax.net.ssl.SSLSocketFactory

/**
 * Android composition boundary for an explicitly approved federation-revocation
 * delivery. This is a host service, not a model capability: callers must obtain
 * human approval before calling deliver(). It never creates an identity, signs
 * a revocation, or enqueues an event.
 */
class AndroidOrionFederationRevocationDeliveryCoordinator(
    private val identities: AndroidOrionFederationIdentityService,
    allowedEndpointHost: String,
    sslSocketFactory: SSLSocketFactory,
    bridgeTokenProvider: () -> String
) {
    // Approval tokens exist only in this process and disappear on process death.
    private val humanApprovals = AndroidHumanFederationRevocationApprovalStore()

    private val transport = AndroidOrionFederationRevocationHttpsTransport(
        allowedEndpointHost = allowedEndpointHost,
        sslSocketFactory = sslSocketFactory,
        bridgeTokenProvider = bridgeTokenProvider
    )

    private val coordinator: com.orion.assistant.core.OrionFederationRevocationDeliveryCoordinator by lazy {
        identities.federationRevocationDeliveryCoordinator(transport)
    }

    enum class Result {
        HUMAN_APPROVAL_REQUIRED,
        BACKGROUND_EXECUTION_REQUIRED,
        LOCAL_IDENTITY_UNAVAILABLE,
        RESPONDER_NOT_PINNED,
        EVENT_NOT_QUEUED_FOR_RESPONDER,
        DELIVERY_FAILED,
        INVALID_ENDPOINT,
        ACKNOWLEDGED,
        RETRY_SCHEDULED,
        RETRY_EXHAUSTED,
        ACK_REJECTED,
        NOT_DUE
    }

    /**
     * Show the exact event, responder fingerprint and HTTPS destination before
     * issuing a short-lived, one-use approval bound to those exact values.
     */
    fun confirmAndIssue(
        activity: Activity, eventId: String, responder: OrionFederatedDevice, endpoint: String,
        onConfirmed: (String) -> Unit, onCancelled: () -> Unit = {}
    ) {
        if (runCatching { transport.validateEndpoint(endpoint) }.isFailure) {
            onCancelled()
            return
        }
        if (identities.existingIdentity() == null ||
            !isQueuedForPinnedResponder(eventId, responder, Instant.now().epochSecond)) {
            onCancelled()
            return
        }
        humanApprovals.confirmAndIssue(activity, eventId, responder, endpoint, onConfirmed, onCancelled)
    }

    private fun isQueuedForPinnedResponder(
        eventId: String, responder: OrionFederatedDevice, nowEpochSeconds: Long
    ): Boolean = runCatching {
        val pinned = identities.peerTrustStore().listTrustedPeers().singleOrNull { peer ->
            peer.device.deviceId == responder.deviceId && peer.expiresAtEpochSeconds > nowEpochSeconds &&
                sameDevice(peer.device, responder)
        } ?: return@runCatching false
        identities.federationRevocationOutbox().snapshot().any { entry ->
            entry.eventId == eventId && entry.responderDeviceId == pinned.device.deviceId &&
                entry.state in setOf(OrionFederationRevocationDeliveryState.PENDING, OrionFederationRevocationDeliveryState.IN_FLIGHT)
        }
    }.getOrDefault(false)

    /**
     * Deliver only after the host UI has completed an explicit human approval.
     * The responder must still be the exact, unexpired pinned identity at send
     * time; approval cannot override a revoked or rotated peer.
     */
    fun deliver(
        eventId: String,
        responder: OrionFederatedDevice,
        endpoint: String,
        oneTimeHumanApprovalId: String,
        nowEpochSeconds: Long = Instant.now().epochSecond
    ): Result {
        // The CORE delivery coordinator performs blocking HTTPS I/O.
        // Refuse main-thread invocation before consuming the one-shot approval.
        if (Looper.myLooper() == Looper.getMainLooper())
            return Result.BACKGROUND_EXECUTION_REQUIRED
        if (runCatching { transport.validateEndpoint(endpoint) }.isFailure)
            return Result.INVALID_ENDPOINT
        if (!humanApprovals.consume(oneTimeHumanApprovalId, eventId, responder, endpoint))
            return Result.HUMAN_APPROVAL_REQUIRED
        if (nowEpochSeconds <= 0L || !responder.isValid()) return Result.RESPONDER_NOT_PINNED
        if (identities.existingIdentity() == null) return Result.LOCAL_IDENTITY_UNAVAILABLE
        val pinned = runCatching {
            identities.peerTrustStore().listTrustedPeers().singleOrNull { peer ->
                peer.device.deviceId == responder.deviceId &&
                    peer.expiresAtEpochSeconds > nowEpochSeconds &&
                    sameDevice(peer.device, responder)
            }?.device
        }.getOrNull() ?: return Result.RESPONDER_NOT_PINNED
        val queued = runCatching {
            identities.federationRevocationOutbox().snapshot().singleOrNull { entry ->
                entry.eventId == eventId &&
                    entry.responderDeviceId == pinned.deviceId &&
                    entry.state in setOf(
                        OrionFederationRevocationDeliveryState.PENDING,
                        OrionFederationRevocationDeliveryState.IN_FLIGHT
                    )
            }
        }.getOrNull() ?: return Result.EVENT_NOT_QUEUED_FOR_RESPONDER
        if (queued.eventId != eventId || queued.responderDeviceId != pinned.deviceId)
            return Result.EVENT_NOT_QUEUED_FOR_RESPONDER

        return when (coordinator.deliver(
            eventId = eventId,
            pinnedResponder = pinned,
            endpoint = endpoint,
            nowEpochSeconds = nowEpochSeconds
        )) {
            OrionFederationRevocationDeliveryResult.ACKNOWLEDGED -> Result.ACKNOWLEDGED
            OrionFederationRevocationDeliveryResult.RETRY_SCHEDULED -> Result.RETRY_SCHEDULED
            OrionFederationRevocationDeliveryResult.RETRY_EXHAUSTED -> Result.RETRY_EXHAUSTED
            OrionFederationRevocationDeliveryResult.ACK_REJECTED -> Result.ACK_REJECTED
            OrionFederationRevocationDeliveryResult.NOT_DUE -> Result.NOT_DUE
            else -> Result.DELIVERY_FAILED
        }
    }

    private fun sameDevice(left: OrionFederatedDevice, right: OrionFederatedDevice): Boolean =
        left.deviceId == right.deviceId &&
            left.signingKeyId == right.signingKeyId &&
            left.signingPublicKey.contentEquals(right.signingPublicKey) &&
            left.protocolVersion == right.protocolVersion &&
            left.keyAgreementPublicKey.contentEquals(right.keyAgreementPublicKey)
}
