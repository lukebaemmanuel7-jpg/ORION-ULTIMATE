package com.orion.assistant.core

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
}
