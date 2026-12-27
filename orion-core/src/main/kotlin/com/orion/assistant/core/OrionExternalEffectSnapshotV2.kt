package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Immutable logical v2 snapshot. This is a CORE model only; it does not imply
 * that the Android store reads or writes this format yet.
 */
data class OrionExternalEffectSnapshotV2(
    val generation: Long,
    val effects: List<OrionExternalEffectEntry>,
    val auditEvents: List<OrionExternalEffectAuditEvent>,
    val approvalConsumptions: List<OrionExternalEffectApprovalConsumption>
) {
    fun isValid(): Boolean = OrionExternalEffectSnapshotV2Codec.validate(this)

    companion object {
        fun migratedFromV1(effects: List<OrionExternalEffectEntry>): OrionExternalEffectSnapshotV2 =
            OrionExternalEffectSnapshotV2(
                generation = 0L,
                effects = effects.toList(),
                auditEvents = emptyList(),
                approvalConsumptions = emptyList()
            )
    }
}

/**
 * Deterministic bounded payload codec for the logical v2 snapshot.
 *
 * Encryption/envelope handling, file locking and AtomicFile publication belong
 * to the Android adapter and are intentionally not implemented here.
 */
object OrionExternalEffectSnapshotV2Codec {
    const val FORMAT_VERSION = 2
    const val MAX_EFFECTS = 4_096
    const val MAX_AUDIT_EVENTS = 2_048
    const val MAX_APPROVAL_CONSUMPTIONS = 4_096
    const val MAX_EVENTS_PER_EFFECT = 64
    const val MAX_EVENT_BYTES = 1_536
    const val MAX_CONSUMPTION_BYTES = 512
    const val MAX_CLEAR_BYTES = 8 * 1024 * 1024
    const val MAX_ADMISSION_BYTES = MAX_CLEAR_BYTES - 512 * 1024

    private const val RECORD_LENGTH_PREFIX_BYTES = 4
    private const val MAX_EVENT_BODY_BYTES = MAX_EVENT_BYTES - RECORD_LENGTH_PREFIX_BYTES
    private const val MAX_CONSUMPTION_BODY_BYTES = MAX_CONSUMPTION_BYTES - RECORD_LENGTH_PREFIX_BYTES

    private const val MAX_TASK_ID = 128
    private const val MAX_EFFECT_ID = 128
    private const val MAX_PROVIDER_ID = 64
    private const val MAX_OPERATION_ID = 96
    private const val MAX_REQUEST_DIGEST = 64
    private const val MAX_IDEMPOTENCY_KEY = 96
    private const val MAX_AUTHORIZATION_REF = 160
    private const val MAX_PROVIDER_REF = 256
    private const val MAX_RECEIPT_DIGEST = 64
    private const val MAX_ERROR_CODE = 64
    private const val MAX_EVENT_ID = 128
    private const val MAX_REASON_CODE = 64
    private const val MAX_REVIEWER_REF = 160
    private const val MAX_EVIDENCE_REF = 256
    private const val MAX_TRANSACTION_ID = 128
    private const val MAX_SHA256 = 64

    /** Encodes only snapshots that satisfy all logical and admission limits. */
    fun encode(snapshot: OrionExternalEffectSnapshotV2): ByteArray {
        require(validate(snapshot)) { "Invalid external-effect v2 snapshot." }
        val sink = BoundedByteArrayOutputStream(MAX_ADMISSION_BYTES)
        DataOutputStream(sink).use { out ->
            out.writeInt(FORMAT_VERSION)
            out.writeLong(snapshot.generation)
            out.writeInt(snapshot.effects.size)
            out.writeInt(snapshot.auditEvents.size)
            out.writeInt(snapshot.approvalConsumptions.size)

            snapshot.effects.forEach { writeEffect(out, it) }
            snapshot.auditEvents.forEach { event ->
                val record = encodeAuditEvent(event)
                out.writeInt(record.size)
                out.write(record)
                record.fill(0)
            }
            snapshot.approvalConsumptions.forEach { consumption ->
                val record = encodeConsumption(consumption)
                out.writeInt(record.size)
                out.write(record)
                record.fill(0)
            }
        }
        return sink.toByteArray()
    }

    /** Strict decoder. It rejects unknown enums, malformed UTF-8 and trailing bytes. */
    fun decode(clear: ByteArray): OrionExternalEffectSnapshotV2 {
        require(clear.size in HEADER_BYTES..MAX_CLEAR_BYTES) { "Invalid v2 snapshot size." }
        val input = DataInputStream(ByteArrayInputStream(clear))
        require(input.readInt() == FORMAT_VERSION) { "Unsupported external-effect payload format." }
        val generation = input.readLong()
        require(generation >= 0) { "Invalid snapshot generation." }

        // Validate all attacker-controlled counts before allocating collections.
        val effectCount = input.readInt()
        val eventCount = input.readInt()
        val consumptionCount = input.readInt()
        require(effectCount in 0..MAX_EFFECTS)
        require(eventCount in 0..MAX_AUDIT_EVENTS)
        require(consumptionCount in 0..MAX_APPROVAL_CONSUMPTIONS)

        val effects = ArrayList<OrionExternalEffectEntry>(effectCount)
        repeat(effectCount) { effects += readEffect(input) }

        val events = ArrayList<OrionExternalEffectAuditEvent>(eventCount)
        repeat(eventCount) {
            val size = input.readInt()
            require(size in 1..MAX_EVENT_BODY_BYTES && size <= input.available())
            val bytes = ByteArray(size).also(input::readFully)
            try {
                events += decodeAuditEvent(bytes)
            } finally {
                bytes.fill(0)
            }
        }

        val consumptions = ArrayList<OrionExternalEffectApprovalConsumption>(consumptionCount)
        repeat(consumptionCount) {
            val size = input.readInt()
            require(size in 1..MAX_CONSUMPTION_BODY_BYTES && size <= input.available())
            val bytes = ByteArray(size).also(input::readFully)
            try {
                consumptions += decodeConsumption(bytes)
            } finally {
                bytes.fill(0)
            }
        }

        require(input.available() == 0) { "Trailing data in v2 snapshot." }
        val snapshot = OrionExternalEffectSnapshotV2(
            generation = generation,
            effects = effects,
            auditEvents = events,
            approvalConsumptions = consumptions
        )
        require(validate(snapshot)) { "Invalid external-effect v2 snapshot invariants." }
        return snapshot
    }

    /** Pure, deterministic migration. Caller must supply an already validated v1 list. */
    fun migrateV1(effects: List<OrionExternalEffectEntry>): OrionExternalEffectSnapshotV2 {
        require(effects.size <= MAX_EFFECTS && effects.all { it.isValid() })
        require(effects.map { it.identity.effectId }.distinct().size == effects.size)
        val migrated = OrionExternalEffectSnapshotV2.migratedFromV1(effects)
        require(validate(migrated)) { "v1 snapshot cannot fit v2 constraints." }
        // Check the exact encoded admission budget before any durable replacement.
        val encoded = encode(migrated)
        encoded.fill(0)
        return migrated
    }

    internal fun validate(snapshot: OrionExternalEffectSnapshotV2): Boolean {
        if (snapshot.generation < 0 ||
            snapshot.effects.size > MAX_EFFECTS ||
            snapshot.auditEvents.size > MAX_AUDIT_EVENTS ||
            snapshot.approvalConsumptions.size > MAX_APPROVAL_CONSUMPTIONS ||
            snapshot.effects.any { !it.isValid() } ||
            snapshot.auditEvents.any { !it.isValid() } ||
            snapshot.approvalConsumptions.any { !it.isValid() }
        ) return false

        if (snapshot.effects.map { it.identity.effectId }.distinct().size != snapshot.effects.size)
            return false
        val effectById = snapshot.effects.associateBy { it.identity.effectId }
        val eventIds = HashSet<String>(snapshot.auditEvents.size)
        val transactionIds = HashSet<String>(snapshot.auditEvents.size)
        val eventsByEffect = HashMap<String, Int>()
        var previousDigest: String? = null
        for ((index, event) in snapshot.auditEvents.withIndex()) {
            val effect = effectById[event.effectId] ?: return false
            if (!event.matchesIdentity(effect.identity) ||
                !eventIds.add(event.eventId) ||
                !transactionIds.add(event.transactionId)
            ) return false
            val perEffect = (eventsByEffect[event.effectId] ?: 0) + 1
            if (perEffect > MAX_EVENTS_PER_EFFECT) return false
            eventsByEffect[event.effectId] = perEffect
            if (index == 0) {
                if (event.previousEventDigest != null) return false
            } else if (event.previousEventDigest != previousDigest) {
                return false
            }
            previousDigest = event.eventDigest
            if (encodedAuditEventSize(event) !in 1..MAX_EVENT_BYTES) return false
        }

        val nonceDigests = HashSet<String>(snapshot.approvalConsumptions.size)
        val consumedEventIds = HashSet<String>(snapshot.approvalConsumptions.size)
        val eventById = snapshot.auditEvents.associateBy { it.eventId }
        for (consumption in snapshot.approvalConsumptions) {
            val event = eventById[consumption.eventId] ?: return false
            if (!nonceDigests.add(consumption.nonceDigest) ||
                !consumedEventIds.add(consumption.eventId) ||
                !consumption.matches(event) ||
                encodedConsumptionSize(consumption) !in 1..MAX_CONSUMPTION_BYTES
            ) return false
        }
        return true
    }

    private fun writeEffect(out: DataOutputStream, entry: OrionExternalEffectEntry) {
        out.writeInt(entry.schemaVersion)
        out.writeText(entry.identity.taskId, MAX_TASK_ID)
        out.writeText(entry.identity.effectId, MAX_EFFECT_ID)
        out.writeText(entry.identity.providerId, MAX_PROVIDER_ID)
        out.writeText(entry.identity.operationId, MAX_OPERATION_ID)
        out.writeText(entry.identity.requestSha256, MAX_REQUEST_DIGEST)
        out.writeText(entry.idempotencyKey, MAX_IDEMPOTENCY_KEY)
        out.writeText(entry.state.name, 40)
        out.writeLong(entry.createdAtEpochMillis)
        out.writeLong(entry.updatedAtEpochMillis)
        out.writeLong(entry.version)
        out.writeInt(entry.attemptCount)
        out.writeText(entry.authorizationRef, MAX_AUTHORIZATION_REF)
        out.writeNullableText(entry.providerOperationRef, MAX_PROVIDER_REF)
        out.writeNullableText(entry.receiptSha256, MAX_RECEIPT_DIGEST)
        out.writeNullableText(entry.lastErrorCode, MAX_ERROR_CODE)
    }

    private fun readEffect(input: DataInputStream): OrionExternalEffectEntry {
        val schema = input.readInt()
        val identity = OrionExternalEffectIdentity(
            taskId = input.readText(MAX_TASK_ID),
            effectId = input.readText(MAX_EFFECT_ID),
            providerId = input.readText(MAX_PROVIDER_ID),
            operationId = input.readText(MAX_OPERATION_ID),
            requestSha256 = input.readText(MAX_REQUEST_DIGEST)
        )
        return OrionExternalEffectEntry(
            schemaVersion = schema,
            identity = identity,
            idempotencyKey = input.readText(MAX_IDEMPOTENCY_KEY),
            state = enumValueOf(input.readText(40)),
            createdAtEpochMillis = input.readLong(),
            updatedAtEpochMillis = input.readLong(),
            version = input.readLong(),
            attemptCount = input.readInt(),
            authorizationRef = input.readText(MAX_AUTHORIZATION_REF),
            providerOperationRef = input.readNullableText(MAX_PROVIDER_REF),
            receiptSha256 = input.readNullableText(MAX_RECEIPT_DIGEST),
            lastErrorCode = input.readNullableText(MAX_ERROR_CODE)
        ).also { require(it.isValid()) { "Invalid effect record." } }
    }

    private fun encodeAuditEvent(event: OrionExternalEffectAuditEvent): ByteArray {
        val sink = BoundedByteArrayOutputStream(MAX_EVENT_BODY_BYTES)
        DataOutputStream(sink).use { out ->
            out.writeInt(event.eventSchemaVersion)
            out.writeText(event.eventId, MAX_EVENT_ID)
            out.writeText(event.effectId, MAX_EFFECT_ID)
            out.writeText(event.identityDigest, MAX_SHA256)
            out.writeText(event.requestSha256, MAX_SHA256)
            out.writeText(event.observedState.name, 40)
            out.writeLong(event.observedVersion)
            out.writeNullableText(event.resultingState?.name, 40)
            out.writeNullableLong(event.resultingVersion)
            out.writeText(event.decision.name, 40)
            out.writeText(event.reasonCode, MAX_REASON_CODE)
            out.writeText(event.reviewerRef, MAX_REVIEWER_REF)
            out.writeText(event.approvalDigest, MAX_SHA256)
            out.writeNullableText(event.evidenceRef, MAX_EVIDENCE_REF)
            out.writeNullableText(event.evidenceDigest, MAX_SHA256)
            out.writeText(event.verificationResult.name, 40)
            out.writeLong(event.timestampEpochMillis)
            out.writeText(event.transactionId, MAX_TRANSACTION_ID)
            out.writeNullableText(event.previousEventDigest, MAX_SHA256)
            out.writeText(event.eventDigest, MAX_SHA256)
        }
        return sink.toByteArray()
    }

    private fun decodeAuditEvent(bytes: ByteArray): OrionExternalEffectAuditEvent {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val event = OrionExternalEffectAuditEvent(
            eventSchemaVersion = input.readInt(),
            eventId = input.readText(MAX_EVENT_ID),
            effectId = input.readText(MAX_EFFECT_ID),
            identityDigest = input.readText(MAX_SHA256),
            requestSha256 = input.readText(MAX_SHA256),
            observedState = enumValueOf(input.readText(40)),
            observedVersion = input.readLong(),
            resultingState = input.readNullableText(40)?.let { enumValueOf<OrionExternalEffectState>(it) },
            resultingVersion = input.readNullableLong(),
            decision = enumValueOf(input.readText(40)),
            reasonCode = input.readText(MAX_REASON_CODE),
            reviewerRef = input.readText(MAX_REVIEWER_REF),
            approvalDigest = input.readText(MAX_SHA256),
            evidenceRef = input.readNullableText(MAX_EVIDENCE_REF),
            evidenceDigest = input.readNullableText(MAX_SHA256),
            verificationResult = enumValueOf(input.readText(40)),
            timestampEpochMillis = input.readLong(),
            transactionId = input.readText(MAX_TRANSACTION_ID),
            previousEventDigest = input.readNullableText(MAX_SHA256),
            eventDigest = input.readText(MAX_SHA256)
        )
        require(input.available() == 0 && event.isValid()) { "Invalid audit event record." }
        return event
    }

    private fun encodeConsumption(value: OrionExternalEffectApprovalConsumption): ByteArray {
        val sink = BoundedByteArrayOutputStream(MAX_CONSUMPTION_BODY_BYTES)
        DataOutputStream(sink).use { out ->
            out.writeInt(value.schemaVersion)
            out.writeText(value.nonceDigest, MAX_SHA256)
            out.writeText(value.approvalDigest, MAX_SHA256)
            out.writeText(value.eventId, MAX_EVENT_ID)
            out.writeText(value.effectId, MAX_EFFECT_ID)
            out.writeText(value.transactionId, MAX_TRANSACTION_ID)
            out.writeLong(value.consumedAtEpochMillis)
        }
        return sink.toByteArray()
    }

    private fun decodeConsumption(bytes: ByteArray): OrionExternalEffectApprovalConsumption {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val value = OrionExternalEffectApprovalConsumption(
            schemaVersion = input.readInt(),
            nonceDigest = input.readText(MAX_SHA256),
            approvalDigest = input.readText(MAX_SHA256),
            eventId = input.readText(MAX_EVENT_ID),
            effectId = input.readText(MAX_EFFECT_ID),
            transactionId = input.readText(MAX_TRANSACTION_ID),
            consumedAtEpochMillis = input.readLong()
        )
        require(input.available() == 0 && value.isValid()) { "Invalid approval consumption record." }
        return value
    }

    private fun encodedAuditEventSize(event: OrionExternalEffectAuditEvent): Int =
        runCatching { encodeAuditEvent(event).size + RECORD_LENGTH_PREFIX_BYTES }.getOrDefault(MAX_EVENT_BYTES + 1)

    private fun encodedConsumptionSize(value: OrionExternalEffectApprovalConsumption): Int =
        runCatching { encodeConsumption(value).size + RECORD_LENGTH_PREFIX_BYTES }.getOrDefault(MAX_CONSUMPTION_BYTES + 1)

    private fun DataOutputStream.writeText(value: String, maxBytes: Int) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        require(bytes.isNotEmpty() && bytes.size <= maxBytes)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataOutputStream.writeNullableText(value: String?, maxBytes: Int) {
        writeByte(if (value == null) 0 else 1)
        value?.let { writeText(it, maxBytes) }
    }

    private fun DataOutputStream.writeNullableLong(value: Long?) {
        writeByte(if (value == null) 0 else 1)
        value?.let { writeLong(it) }
    }

    private fun DataInputStream.readText(maxBytes: Int): String {
        val size = readInt()
        require(size in 1..maxBytes && size <= available())
        val bytes = ByteArray(size).also(::readFully)
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }

    private fun DataInputStream.readNullableText(maxBytes: Int): String? =
        when (readUnsignedByte()) {
            0 -> null
            1 -> readText(maxBytes)
            else -> throw IllegalArgumentException("Invalid nullable text marker.")
        }

    private fun DataInputStream.readNullableLong(): Long? =
        when (readUnsignedByte()) {
            0 -> null
            1 -> readLong()
            else -> throw IllegalArgumentException("Invalid nullable long marker.")
        }

    private class BoundedByteArrayOutputStream(private val limit: Int) : ByteArrayOutputStream() {
        override fun write(value: Int) {
            check(count < limit) { "Snapshot admission byte limit exceeded." }
            super.write(value)
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            require(offset >= 0 && length >= 0 && offset <= buffer.size - length)
            check(length <= limit - count) { "Snapshot admission byte limit exceeded." }
            super.write(buffer, offset, length)
        }
    }

    private const val HEADER_BYTES = 24
}
