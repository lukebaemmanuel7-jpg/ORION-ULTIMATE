package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * In-memory codec for the cross-platform ORION-MEMORY v1 exchange format.
 * The trailing SHA-256 detects corruption; it is not authentication or encryption.
 * Callers must authenticate the transport and encrypt data at rest.
 */
object PortableMemoryRecordCodec {
    private val magic = "ORION-MEMORY".toByteArray(StandardCharsets.US_ASCII)
    private const val version = 1
    const val MAX_RECORD_BYTES = 64 * 1024

    fun encode(record: MemoryRecord): ByteArray {
        require(validShape(record)) { "Invalid ORION portable memory record." }
        val payload = ByteArrayOutputStream()
        DataOutputStream(payload).use { out ->
            out.write(magic)
            out.writeInt(version)
            out.writeString(record.id, 64)
            out.writeString(record.domain.name, 16)
            out.writeString(record.category, 50)
            out.writeString(record.subject, 300)
            out.writeString(record.content, 10_000)
            out.writeString(record.source, 1_000)
            out.writeInt(record.tags.size)
            record.tags.sorted().forEach { out.writeString(it, 48) }
            out.writeLong(record.createdAtEpochMillis)
            out.writeLong(record.updatedAtEpochMillis)
            out.writeInt(record.importance)
            out.writeString(record.fingerprint, 64)
        }
        val body = payload.toByteArray()
        val encoded = ByteArrayOutputStream().also {
            it.write(body)
            it.write(MessageDigest.getInstance("SHA-256").digest(body))
        }.toByteArray()
        require(encoded.size <= MAX_RECORD_BYTES)
        return encoded
    }

    fun decode(bytes: ByteArray): MemoryRecord {
        require(bytes.size in (magic.size + 4 + 32)..MAX_RECORD_BYTES)
        val body = bytes.copyOfRange(0, bytes.size - 32)
        val checksum = bytes.copyOfRange(bytes.size - 32, bytes.size)
        require(MessageDigest.isEqual(checksum, MessageDigest.getInstance("SHA-256").digest(body))) {
            "Portable memory checksum mismatch."
        }
        val input = DataInputStream(ByteArrayInputStream(body))
        val actualMagic = ByteArray(magic.size).also(input::readFully)
        require(actualMagic.contentEquals(magic) && input.readInt() == version)
        val id = input.readString(64)
        val domain = MemoryDomain.valueOf(input.readString(16))
        val category = input.readString(50)
        val subject = input.readString(300)
        val content = input.readString(10_000)
        val source = input.readString(1_000)
        val count = input.readInt()
        require(count in 0..32)
        val encodedTags = (0 until count).map { input.readString(48) }
        require(encodedTags == encodedTags.sorted() && encodedTags.toSet().size == count)
        val created = input.readLong()
        val updated = input.readLong()
        val importance = input.readInt()
        val fingerprint = input.readString(64)
        require(input.available() == 0)
        return MemoryRecord(
            id, domain, category, subject, content, source, encodedTags.toSet(),
            created, updated, importance, fingerprint
        ).also { require(validShape(it)) }
    }

    private fun validShape(r: MemoryRecord): Boolean =
        Regex("[a-f0-9]{32}").matches(r.id) &&
            Regex("[a-f0-9]{64}").matches(r.fingerprint) &&
            r.category.isNotBlank() && r.category.length <= 50 &&
            r.subject.isNotBlank() && r.subject.length <= 300 &&
            r.content.isNotBlank() && r.content.length <= 10_000 &&
            r.source.length <= 1_000 && r.tags.size <= 32 &&
            r.tags.all { it.isNotBlank() && it.length <= 48 } &&
            r.createdAtEpochMillis >= 0 &&
            r.updatedAtEpochMillis >= r.createdAtEpochMillis &&
            r.importance in 0..100 && semanticIdentityValid(r)

    private fun semanticIdentityValid(record: MemoryRecord): Boolean = runCatching {
        val normalized = java.text.Normalizer.normalize(
            "${record.category}|${record.subject}|${record.content}".lowercase(java.util.Locale.ROOT),
            java.text.Normalizer.Form.NFD
        ).replace(Regex("\\\\p{Mn}+"), "")
            .replace(Regex("[ \\\\t\\\\n\\\\x0B\\\\f\\\\r]+"), " ").trim()
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val id = MessageDigest.getInstance("SHA-256")
            .digest("${record.domain.name}|${fingerprint}".toByteArray(StandardCharsets.UTF_8))
            .joinToString("").take(32)
        MessageDigest.isEqual(record.fingerprint.toByteArray(StandardCharsets.US_ASCII),
            fingerprint.toByteArray(StandardCharsets.US_ASCII)) &&
            MessageDigest.isEqual(record.id.toByteArray(StandardCharsets.US_ASCII),
                id.toByteArray(StandardCharsets.US_ASCII))
    }.getOrDefault(false)

    private fun DataOutputStream.writeString(value: String, maxChars: Int) {
        val encoded = value.toByteArray(StandardCharsets.UTF_8)
        require(value.length <= maxChars && encoded.size <= maxChars * 4)
        writeInt(encoded.size)
        write(encoded)
    }

    private fun DataInputStream.readString(maxChars: Int): String {
        val size = readInt()
        require(size in 0..(maxChars * 4) && size <= available())
        val encoded = ByteArray(size).also(::readFully)
        val decoded = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(encoded)).toString()
        require(decoded.length <= maxChars)
        return decoded
    }
}
