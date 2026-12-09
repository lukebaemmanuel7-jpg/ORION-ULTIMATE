package com.orion.assistant.core

import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.StreamReadFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.TreeMap

/**
 * Canonical JSON transport envelope shared with Termux.
 * Signatures cover OrionFederationRevocation.signingPayload(), never JSON bytes.
 */
object OrionFederationRevocationJsonCodec {
    private val mapper = ObjectMapper(JsonFactory.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
    private val device = Regex("[A-Za-z0-9._-]{8,80}")
    private val key = Regex("[a-f0-9]{64}")
    const val MAX_BYTES = 16 * 1024

    @JvmStatic
    fun encode(event: OrionFederationRevocation): ByteArray {
        require(event.isStructurallyValid())
        val root = mapper.createObjectNode()
        root.put("format", "ORION-FEDERATION-REVOCATION")
        root.put("version", 1)
        val issuer = root.putObject("issuer")
        issuer.put("device_id", event.issuer.deviceId)
        issuer.put("display_name", event.issuer.displayName)
        issuer.put("signing_key_id", event.issuer.signingKeyId)
        issuer.put("signing_public_key_base64", Base64.getEncoder().encodeToString(event.issuer.signingPublicKey))
        issuer.put("protocol_version", event.issuer.protocolVersion)
        issuer.put("key_agreement_public_key_base64", Base64.getEncoder().encodeToString(event.issuer.keyAgreementPublicKey))
        root.put("target_device_id", event.targetDeviceId)
        root.put("target_signing_key_id", event.targetSigningKeyId)
        root.put("event_id", event.eventId)
        root.put("registry_version", event.registryVersion)
        root.put("issued_at", event.issuedAtEpochSeconds)
        root.put("signature_base64", Base64.getEncoder().encodeToString(event.signature))
        val raw = canonical(root)
        require(raw.size <= MAX_BYTES)
        return raw
    }

    @JvmStatic
    fun decode(raw: ByteArray): OrionFederationRevocation {
        require(raw.isNotEmpty() && raw.size <= MAX_BYTES)
        val root = mapper.readTree<JsonNode>(raw)
        require(root is ObjectNode && root.fieldNames().asSequence().toSet() == setOf(
            "format", "version", "issuer", "target_device_id", "target_signing_key_id",
            "event_id", "registry_version", "issued_at", "signature_base64"
        ))
        require(canonical(root).contentEquals(raw))
        require(root.requiredText("format") == "ORION-FEDERATION-REVOCATION")
        require(root.requiredLong("version") == 1L)
        val node = root.get("issuer")
        require(node is ObjectNode && node.fieldNames().asSequence().toSet() == setOf(
            "device_id", "display_name", "signing_key_id", "signing_public_key_base64",
            "protocol_version", "key_agreement_public_key_base64"
        ))
        val issuer = OrionFederatedDevice(
            node.requiredText("device_id"),
            node.requiredText("display_name"),
            node.requiredText("signing_key_id"),
            decodeBase64(node.requiredText("signing_public_key_base64"), 1..512),
            node.requiredLong("protocol_version").toInt().also { require(it in 1..2) },
            decodeBase64(node.requiredText("key_agreement_public_key_base64"), 0..256)
        )
        val event = OrionFederationRevocation(
            issuer = issuer,
            targetDeviceId = root.requiredText("target_device_id"),
            targetSigningKeyId = root.requiredText("target_signing_key_id"),
            eventId = root.requiredText("event_id"),
            registryVersion = root.requiredLong("registry_version"),
            issuedAtEpochSeconds = root.requiredLong("issued_at"),
            signature = decodeBase64(root.requiredText("signature_base64"), 64..64)
        )
        require(event.isStructurallyValid())
        return event
    }

    private fun ObjectNode.requiredText(name: String): String {
        val value = get(name)
        require(value != null && value.isTextual)
        return value.textValue()
    }

    private fun ObjectNode.requiredLong(name: String): Long {
        val value = get(name)
        require(value != null && value.isIntegralNumber && value.canConvertToLong())
        return value.longValue()
    }

    private fun decodeBase64(value: String, size: IntRange): ByteArray {
        val bytes = Base64.getDecoder().decode(value)
        require(bytes.size in size && Base64.getEncoder().encodeToString(bytes) == value)
        return bytes
    }

    private fun canonical(node: JsonNode): ByteArray = mapper.writeValueAsBytes(sort(node))
    private fun sort(node: JsonNode): JsonNode {
        if (node !is ObjectNode) return node.deepCopy<JsonNode>()
        val result = mapper.createObjectNode()
        val fields = TreeMap<String, JsonNode>()
        node.fields().forEachRemaining { fields[it.key] = sort(it.value) }
        fields.forEach { (name, value) -> result.set<JsonNode>(name, value) }
        return result
    }
}
