package com.orion.assistant.core

import android.content.Context
import java.time.Instant

/** Resolves ACK signers only from the encrypted pinned-peer registry. */
class AndroidOrionFederationRevocationAckVerifier(
    context: Context,
    private val identities: AndroidOrionFederationIdentityService
) {
    private val replay = AndroidKeystoreAuthenticatedReplayStore(context.applicationContext)

    fun verify(
        rawAck: ByteArray, rawEvent: ByteArray, event: OrionFederationRevocation,
        expectedResponder: OrionFederatedDevice,
        nowEpochSeconds: Long = Instant.now().epochSecond
    ): OrionFederationRevocationAck? = runCatching {
        require(expectedResponder.isValid())
        val local = identities.existingIdentity() ?: error("Identité locale absente")
        require(event.issuer.deviceId == local.deviceId &&
            event.issuer.signingKeyId == local.signingKeyId)
        val pinned = identities.peerTrustStore().listTrustedPeers().singleOrNull {
            it.device.deviceId == expectedResponder.deviceId
        } ?: error("Répondant non épinglé")
        require(pinned.expiresAtEpochSeconds > nowEpochSeconds)
        require(pinned.device.signingKeyId == expectedResponder.signingKeyId &&
            pinned.device.signingPublicKey.contentEquals(expectedResponder.signingPublicKey) &&
            pinned.device.protocolVersion == expectedResponder.protocolVersion &&
            pinned.device.keyAgreementPublicKey.contentEquals(expectedResponder.keyAgreementPublicKey))
        OrionFederationRevocationAckProtocol.verify(
            rawAck, rawEvent, event, pinned.device, local.deviceId,
            identities.signatureVerifier(), replay, nowEpochSeconds
        )
    }.getOrNull()
}
