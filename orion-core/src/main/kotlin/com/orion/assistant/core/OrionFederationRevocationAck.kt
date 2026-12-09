package com.orion.assistant.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

data class OrionFederationRevocationAck(
    val ackId: String, val eventId: String, val eventFingerprint: String,
    val issuerDeviceId: String, val targetDeviceId: String, val targetSigningKeyId: String,
    val responderDeviceId: String, val responderSigningKeyId: String,
    val registryVersion: Long, val result: String, val issuedAtEpochSeconds: Long,
    val signature: ByteArray
) {
    fun signingPayload(): ByteArray {
        require(isStructurallyValid())
        return listOf(DOMAIN, ackId, eventId, eventFingerprint, issuerDeviceId,
            targetDeviceId, targetSigningKeyId, responderDeviceId, responderSigningKeyId,
            registryVersion.toString(), result, issuedAtEpochSeconds.toString())
            .joinToString("\n").toByteArray(StandardCharsets.UTF_8)
    }
    fun isStructurallyValid(): Boolean =
        UUID_PATTERN.matches(ackId) && UUID_PATTERN.matches(eventId) &&
        HASH.matches(eventFingerprint) && DEVICE.matches(issuerDeviceId) &&
        DEVICE.matches(targetDeviceId) && HASH.matches(targetSigningKeyId) &&
        DEVICE.matches(responderDeviceId) && HASH.matches(responderSigningKeyId) &&
        registryVersion > 0L && result in RESULTS && issuedAtEpochSeconds > 0L && signature.size == 64

    companion object {
        const val DOMAIN = "ORION-FEDERATION-REVOCATION-ACK-V1"
        val RESULTS = setOf("APPLIED", "ALREADY_APPLIED", "STALE_REGISTRY_VERSION",
            "NOT_FOUND", "ALREADY_REVOKED", "REJECTED")
        private val UUID_PATTERN = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val HASH = Regex("[a-f0-9]{64}")
        private val DEVICE = Regex("[A-Za-z0-9._-]{8,80}")
    }
}

object OrionFederationRevocationAckProtocol {
    fun verify(
        rawAck: ByteArray, rawEvent: ByteArray, event: OrionFederationRevocation,
        expectedResponder: OrionFederatedDevice, localDeviceId: String,
        verifier: OrionSignatureVerifier, replayStore: OrionAuthenticatedReplayStore,
        nowEpochSeconds: Long, maxAgeSeconds: Long = 600L
    ): OrionFederationRevocationAck? = runCatching {
        require(rawAck.isNotEmpty() && rawAck.size <= OrionFederationRevocationAckJsonCodec.MAX_BYTES)
        require(rawEvent.isNotEmpty() && rawEvent.size <= OrionFederationRevocationJsonCodec.MAX_BYTES)
        require(event.isStructurallyValid() && expectedResponder.isValid())
        require(localDeviceId == event.issuer.deviceId && expectedResponder.deviceId != localDeviceId)
        require(maxAgeSeconds in 1L..3600L && nowEpochSeconds > 0L)
        val decodedEvent = OrionFederationRevocationJsonCodec.decode(rawEvent)
        require(decodedEvent.signingPayload().contentEquals(event.signingPayload()) &&
            decodedEvent.signature.contentEquals(event.signature) &&
            decodedEvent.issuer.signingPublicKey.contentEquals(event.issuer.signingPublicKey) &&
            decodedEvent.issuer.protocolVersion == event.issuer.protocolVersion &&
            decodedEvent.issuer.keyAgreementPublicKey.contentEquals(event.issuer.keyAgreementPublicKey))
        val ack = OrionFederationRevocationAckJsonCodec.decode(rawAck)
        require(ack.issuerDeviceId == localDeviceId && ack.eventId == event.eventId)
        require(ack.eventFingerprint == sha256(rawEvent))
        require(ack.targetDeviceId == event.targetDeviceId &&
            ack.targetSigningKeyId == event.targetSigningKeyId &&
            ack.registryVersion == event.registryVersion)
        require(ack.responderDeviceId == expectedResponder.deviceId &&
            ack.responderSigningKeyId == expectedResponder.signingKeyId)
        require(ack.issuedAtEpochSeconds <= nowEpochSeconds &&
            nowEpochSeconds - ack.issuedAtEpochSeconds <= maxAgeSeconds)
        require(verifier.verify(expectedResponder, ack.signingPayload(), ack.signature))
        require(replayStore.acceptAuthenticated(ack.ackId, 0L, sha256(rawAck)))
        ack
    }.getOrNull()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

object OrionFederationRevocationAckJsonCodec {
    private val mapper = com.fasterxml.jackson.databind.ObjectMapper(
        com.fasterxml.jackson.core.JsonFactory.builder()
            .enable(com.fasterxml.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
    const val MAX_BYTES = 4 * 1024
    private val fields = setOf("protocol", "version", "ack_id", "event_id", "event_fingerprint",
        "issuer_device_id", "target_device_id", "target_signing_key_id", "responder_device_id",
        "responder_signing_key_id", "registry_version", "result", "issued_at", "signature_base64")

    fun decode(raw: ByteArray): OrionFederationRevocationAck {
        require(raw.isNotEmpty() && raw.size <= MAX_BYTES)
        val root = mapper.readTree<com.fasterxml.jackson.databind.JsonNode>(raw)
        require(root is com.fasterxml.jackson.databind.node.ObjectNode &&
            root.fieldNames().asSequence().toSet() == fields)
        require(mapper.writeValueAsBytes(sort(root)).contentEquals(raw))
        require(root.text("protocol") == "ORION-FEDERATION-REVOCATION-ACK" && root.number("version") == 1L)
        val encoded = root.text("signature_base64")
        val signature = Base64.getDecoder().decode(encoded)
        require(signature.size == 64 && Base64.getEncoder().encodeToString(signature) == encoded)
        return OrionFederationRevocationAck(
            root.text("ack_id"), root.text("event_id"), root.text("event_fingerprint"),
            root.text("issuer_device_id"), root.text("target_device_id"),
            root.text("target_signing_key_id"), root.text("responder_device_id"),
            root.text("responder_signing_key_id"), root.number("registry_version"),
            root.text("result"), root.number("issued_at"), signature
        ).also { require(it.isStructurallyValid()) }
    }
    private fun com.fasterxml.jackson.databind.JsonNode.text(name: String): String {
        val value = get(name); require(value != null && value.isTextual); return value.textValue()
    }
    private fun com.fasterxml.jackson.databind.JsonNode.number(name: String): Long {
        val value = get(name); require(value != null && value.isIntegralNumber && value.canConvertToLong())
        return value.longValue()
    }
    private fun sort(node: com.fasterxml.jackson.databind.JsonNode): com.fasterxml.jackson.databind.JsonNode {
        if (node !is com.fasterxml.jackson.databind.node.ObjectNode) return node.deepCopy()
        val result = mapper.createObjectNode()
        node.fieldNames().asSequence().toList().sorted().forEach {
            result.set<com.fasterxml.jackson.databind.JsonNode>(it, sort(node.get(it)))
        }
        return result
    }
}
