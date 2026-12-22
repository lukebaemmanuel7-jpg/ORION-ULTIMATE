package com.orion.assistant.core

import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.StreamReadFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import com.fasterxml.jackson.databind.node.ObjectNode
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.TreeMap

/**
 * Strict Kotlin/JVM implementation of the ORION sync v1 JSON boundary.
 *
 * The codec deliberately validates wire shape and canonical bytes before
 * exposing typed values. Signature verification, peer trust, replay checks,
 * consent, and durable application remain responsibilities of higher layers.
 */
object OrionSyncV1JsonCodec {
    private val mapper = ObjectMapper(
        JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build()
    )

    private val hashPattern = Regex("[a-f0-9]{64}")
    private val idPattern = Regex("[a-f0-9]{32}")
    private val batchPattern = Regex("batch-[a-f0-9]{32}")
    private val devicePattern = Regex("[A-Za-z0-9._-]{8,80}")
    private val keyPattern = Regex("[a-f0-9]{64}")
    private val sessionPattern = Regex("[A-Za-z0-9-]{16,64}")
    private val allowedDomains = setOf("KNOWLEDGE", "DOCUMENT", "TASK")

    data class BatchRecord(
        val id: String,
        val domain: String,
        val fingerprint: String,
        val encodedMemoryRecord: ByteArray
    )

    data class Batch(
        val batchId: String,
        val peerDeviceId: String,
        val batchIndex: Long,
        val records: List<BatchRecord>,
        val canonicalBytes: ByteArray
    )

    data class Wire(
        val senderDeviceId: String,
        val senderKeyId: String,
        val recipientDeviceId: String,
        val sessionId: String,
        val sequence: Long,
        val payloadSha256: String,
        val payload: ByteArray,
        val signature: ByteArray,
        val canonicalBytes: ByteArray
    )

    data class Ack(
        val senderDeviceId: String,
        val senderKeyId: String,
        val recipientDeviceId: String,
        val sessionId: String,
        val sequence: Long,
        val batchId: String,
        val batchDigest: String,
        val signature: ByteArray,
        val canonicalBytes: ByteArray
    )

    @JvmStatic
    fun decodeBatch(raw: ByteArray, expectedRecipient: String): Batch {
        require(raw.isNotEmpty() && raw.size <= MAX_BATCH_BYTES) { "Batch size invalid" }
        require(devicePattern.matches(expectedRecipient)) { "Expected recipient invalid" }
        val root = parseCanonicalObject(raw, setOf(
            "format", "version", "batch_id", "peer_device_id", "batch_index", "records"
        ))
        require(text(root, "format") == "ORION-SYNC-BATCH")
        require(integer(root, "version") == 1L)
        val batchId = text(root, "batch_id")
        val peer = text(root, "peer_device_id")
        require(batchPattern.matches(batchId) && peer == expectedRecipient)
        val index = integer(root, "batch_index")
        require(index in 0L..1_000_000L)
        val rows = root.get("records")
        require(rows is ArrayNode && rows.size() in 1..64)
        val seen = HashSet<String>()
        val records = rows.map { node ->
            require(node is ObjectNode)
            requireExactFields(node, setOf("id", "domain", "fingerprint", "ormem_base64"))
            val id = text(node, "id")
            val domain = text(node, "domain")
            val fingerprint = text(node, "fingerprint")
            val encoded = decodeCanonicalBase64(text(node, "ormem_base64"))
            require(idPattern.matches(id) && seen.add(id))
            require(domain in allowedDomains && hashPattern.matches(fingerprint))
            val portableRecord = PortableMemoryRecordCodec.decode(encoded)
            require(portableRecord.id == id)
            require(portableRecord.domain.name == domain)
            require(portableRecord.fingerprint == fingerprint)
            BatchRecord(id, domain, fingerprint, encoded)
        }
        require(records.map { it.id } == records.map { it.id }.sorted()) {
            "Batch records must be sorted by id"
        }
        return Batch(batchId, peer, index, records, raw.copyOf())
    }

    @JvmStatic
    fun decodeWire(raw: ByteArray, expectedSender: String, expectedRecipient: String): Wire {
        require(raw.isNotEmpty() && raw.size <= MAX_WIRE_BYTES) { "Wire size invalid" }
        require(devicePattern.matches(expectedSender) && devicePattern.matches(expectedRecipient))
        val root = parseCanonicalObject(raw, setOf(
            "format", "version", "sender_device_id", "sender_key_id",
            "recipient_device_id", "session_id", "sequence", "payload_sha256",
            "payload_base64", "signature_base64"
        ))
        require(text(root, "format") == "ORION-SYNC-WIRE")
        require(integer(root, "version") == 1L)
        val sender = text(root, "sender_device_id")
        val key = text(root, "sender_key_id")
        val recipient = text(root, "recipient_device_id")
        val session = text(root, "session_id")
        val sequence = integer(root, "sequence")
        val digest = text(root, "payload_sha256")
        require(sender == expectedSender && recipient == expectedRecipient && sender != recipient)
        require(keyPattern.matches(key) && sessionPattern.matches(session))
        require(sequence >= 0L && hashPattern.matches(digest))
        val payload = decodeCanonicalBase64(text(root, "payload_base64"))
        val signature = decodeCanonicalBase64(text(root, "signature_base64"))
        require(signature.size == 64)
        require(sha256(payload) == digest)
        val batch = decodeBatch(payload, expectedRecipient)
        require(batch.peerDeviceId == recipient)
        return Wire(sender, key, recipient, session, sequence, digest, payload, signature, raw.copyOf())
    }

    @JvmStatic
    fun decodeAck(raw: ByteArray, expectedSender: String, expectedRecipient: String): Ack {
        require(raw.isNotEmpty() && raw.size <= MAX_ACK_BYTES) { "ACK size invalid" }
        require(devicePattern.matches(expectedSender) && devicePattern.matches(expectedRecipient))
        val root = parseCanonicalObject(raw, setOf(
            "format", "version", "sender_device_id", "sender_key_id",
            "recipient_device_id", "session_id", "sequence", "batch_id",
            "batch_digest", "signature_base64"
        ))
        require(text(root, "format") == "ORION-SYNC-ACK")
        require(integer(root, "version") == 1L)
        val sender = text(root, "sender_device_id")
        val key = text(root, "sender_key_id")
        val recipient = text(root, "recipient_device_id")
        val session = text(root, "session_id")
        val sequence = integer(root, "sequence")
        val batchId = text(root, "batch_id")
        val digest = text(root, "batch_digest")
        val signature = decodeCanonicalBase64(text(root, "signature_base64"))
        require(sender == expectedSender && recipient == expectedRecipient && sender != recipient)
        require(keyPattern.matches(key) && sessionPattern.matches(session))
        require(sequence >= 0L && batchPattern.matches(batchId) && hashPattern.matches(digest))
        require(signature.size == 64)
        return Ack(sender, key, recipient, session, sequence, batchId, digest, signature, raw.copyOf())
    }

    /** Build a canonical batch and validate every embedded ORION-MEMORY record. */
    @JvmStatic
    fun encodeBatch(
        batchId: String,
        peerDeviceId: String,
        batchIndex: Long,
        records: List<BatchRecord>
    ): ByteArray {
        require(records.size in 1..64)
        val root = mapper.createObjectNode()
        root.put("format", "ORION-SYNC-BATCH")
        root.put("version", 1)
        root.put("batch_id", batchId)
        root.put("peer_device_id", peerDeviceId)
        root.put("batch_index", batchIndex)
        val rows = root.putArray("records")
        records.sortedBy { it.id }.forEach { record ->
            val row = rows.addObject()
            row.put("id", record.id)
            row.put("domain", record.domain)
            row.put("fingerprint", record.fingerprint)
            row.put("ormem_base64", Base64.getEncoder().encodeToString(record.encodedMemoryRecord))
        }
        val raw = canonicalBytes(root)
        decodeBatch(raw, peerDeviceId)
        return raw
    }

    /** Build canonical signed-wire JSON; the caller supplies the 64-byte P-256 signature. */
    @JvmStatic
    fun encodeWire(
        senderDeviceId: String,
        senderKeyId: String,
        recipientDeviceId: String,
        sessionId: String,
        sequence: Long,
        payload: ByteArray,
        signature: ByteArray
    ): ByteArray {
        require(signature.size == 64)
        val root = mapper.createObjectNode()
        root.put("format", "ORION-SYNC-WIRE")
        root.put("version", 1)
        root.put("sender_device_id", senderDeviceId)
        root.put("sender_key_id", senderKeyId)
        root.put("recipient_device_id", recipientDeviceId)
        root.put("session_id", sessionId)
        root.put("sequence", sequence)
        root.put("payload_sha256", sha256(payload))
        root.put("payload_base64", Base64.getEncoder().encodeToString(payload))
        root.put("signature_base64", Base64.getEncoder().encodeToString(signature))
        val raw = canonicalBytes(root)
        decodeWire(raw, senderDeviceId, recipientDeviceId)
        return raw
    }

    /** Build canonical signed ACK JSON; the caller supplies the 64-byte P-256 signature. */
    @JvmStatic
    fun encodeAck(
        senderDeviceId: String,
        senderKeyId: String,
        recipientDeviceId: String,
        sessionId: String,
        sequence: Long,
        batchId: String,
        batchDigest: String,
        signature: ByteArray
    ): ByteArray {
        require(signature.size == 64)
        val root = mapper.createObjectNode()
        root.put("format", "ORION-SYNC-ACK")
        root.put("version", 1)
        root.put("sender_device_id", senderDeviceId)
        root.put("sender_key_id", senderKeyId)
        root.put("recipient_device_id", recipientDeviceId)
        root.put("session_id", sessionId)
        root.put("sequence", sequence)
        root.put("batch_id", batchId)
        root.put("batch_digest", batchDigest)
        root.put("signature_base64", Base64.getEncoder().encodeToString(signature))
        val raw = canonicalBytes(root)
        decodeAck(raw, senderDeviceId, recipientDeviceId)
        return raw
    }

    /** Canonical unsigned WIRE transcript matching the Termux Python signer. */
    @JvmStatic
    fun wireSigningPayload(
        senderDeviceId: String,
        senderKeyId: String,
        recipientDeviceId: String,
        sessionId: String,
        sequence: Long,
        payload: ByteArray
    ): ByteArray {
        require(payload.isNotEmpty() && payload.size <= MAX_BATCH_BYTES)
        val root = mapper.createObjectNode()
        root.put("format", "ORION-SYNC-WIRE")
        root.put("version", 1)
        root.put("sender_device_id", senderDeviceId)
        root.put("sender_key_id", senderKeyId)
        root.put("recipient_device_id", recipientDeviceId)
        root.put("session_id", sessionId)
        root.put("sequence", sequence)
        root.put("payload_sha256", sha256(payload))
        root.put("payload_base64", Base64.getEncoder().encodeToString(payload))
        return canonicalBytes(root)
    }

    /** Canonical unsigned ACK transcript used by the P-256 signature verifier. */
    @JvmStatic
    fun ackSigningPayload(ack: Ack): ByteArray {
        val root = mapper.createObjectNode()
        root.put("format", "ORION-SYNC-ACK")
        root.put("version", 1)
        root.put("sender_device_id", ack.senderDeviceId)
        root.put("sender_key_id", ack.senderKeyId)
        root.put("recipient_device_id", ack.recipientDeviceId)
        root.put("session_id", ack.sessionId)
        root.put("sequence", ack.sequence)
        root.put("batch_id", ack.batchId)
        root.put("batch_digest", ack.batchDigest)
        return canonicalBytes(root)
    }

    /** Canonical UTF-8 JSON for a caller-supplied JSON object. */
    @JvmStatic
    fun canonicalizeObject(raw: ByteArray): ByteArray {
        val node = parseJson(raw)
        require(node is ObjectNode) { "JSON root must be an object" }
        return canonicalBytes(node)
    }

    private fun parseCanonicalObject(raw: ByteArray, fields: Set<String>): ObjectNode {
        val node = parseJson(raw)
        require(node is ObjectNode) { "JSON root must be an object" }
        requireExactFields(node, fields)
        require(canonicalBytes(node).contentEquals(raw)) { "JSON is not canonical UTF-8" }
        return node
    }

    private fun parseJson(raw: ByteArray): JsonNode {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = decoder.decode(ByteBuffer.wrap(raw)).toString()
        require(!text.startsWith('\uFEFF')) { "UTF-8 BOM is forbidden" }
        mapper.factory.createParser(text).use { parser ->
            val root = mapper.readTree<JsonNode>(parser) ?: error("Empty JSON")
            require(parser.nextToken() == null) { "Trailing JSON content" }
            return root
        }
    }

    private fun canonicalBytes(node: JsonNode): ByteArray =
        mapper.writeValueAsBytes(sortRecursively(node))

    private fun sortRecursively(node: JsonNode): JsonNode = when {
        node is ObjectNode -> {
            val sorted = ObjectNode(JsonNodeFactory.instance)
            val fields = TreeMap<String, JsonNode>()
            node.fields().forEachRemaining { fields[it.key] = sortRecursively(it.value) }
            fields.forEach { (key, value) -> sorted.set<JsonNode>(key, value) }
            sorted
        }
        node is ArrayNode -> {
            val array = ArrayNode(JsonNodeFactory.instance)
            node.forEach { array.add(sortRecursively(it)) }
            array
        }
        else -> node
    }

    private fun requireExactFields(node: ObjectNode, expected: Set<String>) {
        val actual = node.fieldNames().asSequence().toSet()
        require(actual == expected) { "JSON fields differ from v1 schema" }
    }

    private fun text(node: ObjectNode, field: String): String {
        val value = node.get(field)
        require(value != null && value.isTextual) { "$field must be a JSON string" }
        return value.textValue()
    }

    private fun integer(node: ObjectNode, field: String): Long {
        val value = node.get(field)
        require(value != null && value.isIntegralNumber && value.canConvertToLong()) {
            "$field must be an exact JSON integer"
        }
        return value.longValue()
    }

    private fun decodeCanonicalBase64(value: String): ByteArray {
        val decoded = try {
            Base64.getDecoder().decode(value)
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid standard Base64", error)
        }
        require(Base64.getEncoder().encodeToString(decoded) == value) {
            "Non-canonical Base64"
        }
        return decoded
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    const val MAX_BATCH_BYTES = 4 * 1024 * 1024
    const val MAX_WIRE_BYTES = 6 * 1024 * 1024
    const val MAX_ACK_BYTES = 16 * 1024
}
