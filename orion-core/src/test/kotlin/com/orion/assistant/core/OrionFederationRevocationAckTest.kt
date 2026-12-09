package com.orion.assistant.core

import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class OrionFederationRevocationAckTest {
    private fun device(id: String, key: ByteArray): OrionFederatedDevice {
        val hash = MessageDigest.getInstance("SHA-256").digest(key).joinToString("") { "%02x".format(it) }
        return OrionFederatedDevice(id, id, hash, key)
    }
    private fun ackJson(ackId: String, event: OrionFederationRevocation, rawEvent: ByteArray,
                        responder: OrionFederatedDevice): ByteArray {
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(rawEvent).joinToString("") { "%02x".format(it) }
        val fields = sortedMapOf(
            "ack_id" to "\""+ackId+"\"", "event_fingerprint" to "\""+fingerprint+"\"",
            "event_id" to "\""+event.eventId+"\"", "issued_at" to "1000",
            "issuer_device_id" to "\""+event.issuer.deviceId+"\"",
            "protocol" to "\"ORION-FEDERATION-REVOCATION-ACK\"",
            "registry_version" to event.registryVersion.toString(),
            "responder_device_id" to "\""+responder.deviceId+"\"",
            "responder_signing_key_id" to "\""+responder.signingKeyId+"\"",
            "result" to "\"APPLIED\"",
            "signature_base64" to "\""+Base64.getEncoder().encodeToString(ByteArray(64) { 9 })+"\"",
            "target_device_id" to "\""+event.targetDeviceId+"\"",
            "target_signing_key_id" to "\""+event.targetSigningKeyId+"\"", "version" to "1")
        return fields.entries.joinToString(",", "{", "}") { "\""+it.key+"\":"+it.value }.toByteArray()
    }

    @Test fun verifiesExactRequestAndPinnedResponder() {
        val issuer = device("android-issuer-0001", byteArrayOf(1, 2, 3))
        val responder = device("termux-responder-01", byteArrayOf(4, 5, 6))
        val event = OrionFederationRevocation(issuer, "target-device-0001", "a".repeat(64),
            "123e4567-e89b-12d3-a456-426614174000", 2L, 900L, ByteArray(64) { 7 })
        val rawEvent = OrionFederationRevocationJsonCodec.encode(event)
        val ackId = "123e4567-e89b-12d3-a456-426614174001"
        var calls = 0
        val replay = OrionAuthenticatedReplayStore { session, seq, hash ->
            calls++; session == ackId && seq == 0L && hash.matches(Regex("[a-f0-9]{64}"))
        }
        val result = OrionFederationRevocationAckProtocol.verify(
            ackJson(ackId, event, rawEvent, responder), rawEvent, event, responder,
            issuer.deviceId, OrionSignatureVerifier { peer, _, sig ->
                peer.signingKeyId == responder.signingKeyId && sig.contentEquals(ByteArray(64) { 9 })
            }, replay, 1001L)
        assertEquals("APPLIED", result?.result)
        assertEquals(
            listOf(
                OrionFederationRevocationAck.DOMAIN, ackId, event.eventId,
                MessageDigest.getInstance("SHA-256").digest(rawEvent).joinToString("") { "%02x".format(it) },
                issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
                responder.deviceId, responder.signingKeyId, event.registryVersion.toString(),
                "APPLIED", "1000"
            ).joinToString("\n"),
            result?.signingPayload()?.toString(Charsets.UTF_8)
        )
        assertEquals(1, calls)
    }

    @Test fun rejectsWrongRequestResponderAndExpiredAckBeforeReplayCommit() {
        val issuer = device("android-issuer-0001", byteArrayOf(1, 2, 3))
        val responder = device("termux-responder-01", byteArrayOf(4, 5, 6))
        val impostor = device("termux-impostor-01", byteArrayOf(7, 8, 9))
        val event = OrionFederationRevocation(issuer, "target-device-0001", "a".repeat(64),
            "123e4567-e89b-12d3-a456-426614174000", 2L, 900L, ByteArray(64) { 7 })
        val rawEvent = OrionFederationRevocationJsonCodec.encode(event)
        val ack = ackJson("123e4567-e89b-12d3-a456-426614174001", event, rawEvent, responder)
        var replayCalls = 0
        val replay = OrionAuthenticatedReplayStore { _, _, _ -> replayCalls++; true }
        val verifier = OrionSignatureVerifier { _, _, _ -> true }
        assertNull(OrionFederationRevocationAckProtocol.verify(
            ack, rawEvent + byteArrayOf(1), event, responder, issuer.deviceId, verifier, replay, 1001L))
        assertNull(OrionFederationRevocationAckProtocol.verify(
            ack, rawEvent, event, impostor, issuer.deviceId, verifier, replay, 1001L))
        assertNull(OrionFederationRevocationAckProtocol.verify(
            ack, rawEvent, event, responder, issuer.deviceId, verifier, replay, 2000L))
        assertEquals(0, replayCalls)
    }

    @Test fun rejectsNonCanonicalAckBytes() {
        val issuer = device("android-issuer-0001", byteArrayOf(1, 2, 3))
        val responder = device("termux-responder-01", byteArrayOf(4, 5, 6))
        val event = OrionFederationRevocation(issuer, "target-device-0001", "a".repeat(64),
            "123e4567-e89b-12d3-a456-426614174000", 2L, 900L, ByteArray(64) { 7 })
        val raw = ackJson("123e4567-e89b-12d3-a456-426614174001", event, OrionFederationRevocationJsonCodec.encode(event), responder)
        assertNull(runCatching { OrionFederationRevocationAckJsonCodec.decode(raw + byteArrayOf(0x20)) }.getOrNull())
    }
    @Test fun sharedGoldenVectorMatchesAckTranscriptAcrossPlatforms() {
        val fixture = requireNotNull(javaClass.getResourceAsStream(
            "/federation/revocation-ack-v1-golden.json"
        )).bufferedReader(Charsets.UTF_8).use {
            com.fasterxml.jackson.databind.ObjectMapper().readTree(it.readText())
        }
        fun field(name: String) = fixture.requiredText(name)
        val ack = OrionFederationRevocationAck(
            field("ack_id"), field("event_id"), field("event_fingerprint"),
            field("issuer_device_id"), field("target_device_id"),
            field("target_signing_key_id"), field("responder_device_id"),
            field("responder_signing_key_id"), fixture.get("registry_version").longValue(),
            field("result"), fixture.get("issued_at").longValue(), ByteArray(64) { it.toByte() }
        )
        assertEquals(field("protocol"), OrionFederationRevocationAck.DOMAIN)
        assertEquals(field("signing_transcript"), ack.signingPayload().toString(Charsets.UTF_8))
    }

    private fun com.fasterxml.jackson.databind.JsonNode.requiredText(name: String): String {
        val value = get(name)
        require(value != null && value.isTextual)
        return value.textValue()
    }

}
