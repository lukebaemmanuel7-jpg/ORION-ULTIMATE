package com.orion.assistant.core

import java.security.MessageDigest
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OrionSyncV1JsonCodecTest {
    private val recipient = "device-00000001"
    private val sender = "device-00000002"
    private val keyId = "a".repeat(64)
    private val session = "session-000000001"
    private val recordId = "c".repeat(32)
    private val recordFingerprint = "b".repeat(64)
    private val recordBytes = PortableMemoryRecordCodec.encode(
        MemoryRecord(
            id = recordId,
            domain = MemoryDomain.KNOWLEDGE,
            category = "reference",
            subject = "Interop fixture",
            content = "Portable ORION memory fixture",
            createdAtEpochMillis = 1,
            updatedAtEpochMillis = 2,
            fingerprint = recordFingerprint
        )
    )

    private fun batch(): ByteArray = (
        """{"batch_id":"batch-0123456789abcdef0123456789abcdef","batch_index":0,"format":"ORION-SYNC-BATCH","peer_device_id":"$recipient","records":[{"domain":"KNOWLEDGE","fingerprint":"$recordFingerprint","id":"$recordId","ormem_base64":"${Base64.getEncoder().encodeToString(recordBytes)}"}],"version":1}"""
    ).toByteArray(Charsets.UTF_8)

    @Test
    fun decodesCanonicalBatchAndPreservesRecordBytes() {
        val decoded = OrionSyncV1JsonCodec.decodeBatch(batch(), recipient)
        assertEquals("batch-0123456789abcdef0123456789abcdef", decoded.batchId)
        assertEquals("KNOWLEDGE", decoded.records.single().domain)
        assertContentEquals(recordBytes, decoded.records.single().encodedMemoryRecord)
        assertContentEquals(batch(), decoded.canonicalBytes)
    }

    @Test
    fun rejectsDuplicateJsonKeys() {
        val raw = """{"format":"ORION-SYNC-BATCH","format":"ORION-SYNC-BATCH"}""".toByteArray()
        assertFailsWith<Exception> { OrionSyncV1JsonCodec.canonicalizeObject(raw) }
    }

    @Test
    fun rejectsNonCanonicalKeyOrderAndWhitespace() {
        val raw = batch().decodeToString().replace("{\"batch_id\":", "{ \"batch_id\":")
            .toByteArray(Charsets.UTF_8)
        assertFailsWith<IllegalArgumentException> {
            OrionSyncV1JsonCodec.decodeBatch(raw, recipient)
        }
        val normalized = OrionSyncV1JsonCodec.canonicalizeObject(
            """{"z":1,"a":2}""".toByteArray()
        )
        assertEquals("""{"a":2,"z":1}""", normalized.decodeToString())
    }

    @Test
    fun rejectsBooleanWhereIntegerIsRequired() {
        val raw = batch().decodeToString().replace("\"batch_index\":0", "\"batch_index\":false")
            .toByteArray(Charsets.UTF_8)
        assertFailsWith<IllegalArgumentException> {
            OrionSyncV1JsonCodec.decodeBatch(raw, recipient)
        }
    }

    @Test
    fun rejectsUnapprovedDomainAndNonCanonicalBase64() {
        val badDomain = batch().decodeToString().replace("KNOWLEDGE", "PERSONAL")
            .toByteArray(Charsets.UTF_8)
        assertFailsWith<IllegalArgumentException> {
            OrionSyncV1JsonCodec.decodeBatch(badDomain, recipient)
        }
        val badBase64 = batch().decodeToString()
            .replace(Base64.getEncoder().encodeToString(recordBytes), "AB==")
            .toByteArray(Charsets.UTF_8)
        assertFailsWith<IllegalArgumentException> {
            OrionSyncV1JsonCodec.decodeBatch(badBase64, recipient)
        }
    }
    @Test
    fun decodesWireOnlyWhenPayloadDigestAndSignatureShapeAreValid() {
        val payload = batch()
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it) }
        val encodedPayload = Base64.getEncoder().encodeToString(payload)
        val signature = Base64.getEncoder().encodeToString(ByteArray(64))
        val raw = """{"format":"ORION-SYNC-WIRE","payload_base64":"${encodedPayload}","payload_sha256":"${digest}","recipient_device_id":"${recipient}","sender_device_id":"${sender}","sender_key_id":"${keyId}","sequence":4,"session_id":"${session}","signature_base64":"${signature}","version":1}"""
            .toByteArray(Charsets.UTF_8)
        val decoded = OrionSyncV1JsonCodec.decodeWire(raw, sender, recipient)
        assertEquals(4L, decoded.sequence)
        assertContentEquals(payload, decoded.payload)
    }

    @Test
    fun decodesAckWithExpectedPeerAndBatchBinding() {
        val signature = Base64.getEncoder().encodeToString(ByteArray(64))
        val raw = """{"batch_digest":"${"d".repeat(64)}","batch_id":"batch-0123456789abcdef0123456789abcdef","format":"ORION-SYNC-ACK","recipient_device_id":"${recipient}","sender_device_id":"${sender}","sender_key_id":"${keyId}","sequence":4,"session_id":"${session}","signature_base64":"${signature}","version":1}"""
            .toByteArray(Charsets.UTF_8)
        val decoded = OrionSyncV1JsonCodec.decodeAck(raw, sender, recipient)
        assertEquals(4L, decoded.sequence)
        assertEquals("batch-0123456789abcdef0123456789abcdef", decoded.batchId)
    }

    @Test
    fun encodersProducePythonCompatibleCanonicalPayloads() {
        val record = OrionSyncV1JsonCodec.BatchRecord(
            recordId, "KNOWLEDGE", recordFingerprint, recordBytes
        )
        val encodedBatch = OrionSyncV1JsonCodec.encodeBatch(
            "batch-0123456789abcdef0123456789abcdef",
            recipient, 0L, listOf(record)
        )
        assertContentEquals(batch(), encodedBatch)

        val signature = ByteArray(64)
        val encodedWire = OrionSyncV1JsonCodec.encodeWire(
            sender, keyId, recipient, session, 4L, encodedBatch, signature
        )
        assertContentEquals(
            encodedBatch,
            OrionSyncV1JsonCodec.decodeWire(encodedWire, sender, recipient).payload
        )

        val digest = MessageDigest.getInstance("SHA-256").digest(encodedBatch)
            .joinToString("") { "%02x".format(it) }
        val encodedAck = OrionSyncV1JsonCodec.encodeAck(
            recipient, keyId, sender, session, 4L,
            "batch-0123456789abcdef0123456789abcdef", digest, signature
        )
        assertEquals(
            digest,
            OrionSyncV1JsonCodec.decodeAck(encodedAck, recipient, sender).batchDigest
        )
    }

    @Test
    fun ackSignatureTranscriptExcludesSignatureAndUsesCanonicalFieldOrder() {
        val ack = OrionSyncV1JsonCodec.Ack(
            senderDeviceId = sender,
            senderKeyId = keyId,
            recipientDeviceId = recipient,
            sessionId = session,
            sequence = 4L,
            batchId = "batch-0123456789abcdef0123456789abcdef",
            batchDigest = "d".repeat(64),
            signature = ByteArray(64),
            canonicalBytes = byteArrayOf()
        )
        val expected = """{"batch_digest":"${"d".repeat(64)}","batch_id":"batch-0123456789abcdef0123456789abcdef","format":"ORION-SYNC-ACK","recipient_device_id":"${recipient}","sender_device_id":"${sender}","sender_key_id":"${keyId}","sequence":4,"session_id":"${session}","version":1}"""
        assertEquals(expected, OrionSyncV1JsonCodec.ackSigningPayload(ack).decodeToString())
    }

    @Test
    fun wireSignatureTranscriptMatchesCanonicalPythonShape() {
        val payload = batch()
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it) }
        val expected = """{"format":"ORION-SYNC-WIRE","payload_base64":"${Base64.getEncoder().encodeToString(payload)}","payload_sha256":"${digest}","recipient_device_id":"${recipient}","sender_device_id":"${sender}","sender_key_id":"${keyId}","sequence":4,"session_id":"${session}","version":1}"""
        assertEquals(expected, OrionSyncV1JsonCodec.wireSigningPayload(
            sender, keyId, recipient, session, 4L, payload
        ).decodeToString())
    }

}
