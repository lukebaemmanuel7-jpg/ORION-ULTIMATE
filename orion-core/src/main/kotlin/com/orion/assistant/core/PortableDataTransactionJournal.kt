package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64

internal data class PortableDataTransactionEntry(
    val path: String,
    val hadOriginal: Boolean,
    val originalSize: Long? = null,
    val originalSha256: String? = null
)

internal data class PortableDataTransactionJournal(
    val entries: List<PortableDataTransactionEntry>
)

/**
 * Strict, bounded write-ahead journal for one filesystem import.
 *
 * The journal is immutable PREPARED intent. A separate durable COMMITTED marker
 * decides whether startup recovery rolls the transaction back or keeps it.
 */
internal object PortableDataTransactionJournalCodec {
    private const val HEADER = "ORION-DATA-TXN"
    private const val VERSION = "1"
    private const val MAX_ENTRIES = 4096
    private const val MAX_BYTES = 1024 * 1024
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun encode(entries: List<PortableDataTransactionEntry>): ByteArray? {
        if (entries.size > MAX_ENTRIES) return null
        val seen = HashSet<String>()
        val body = StringBuilder()
        for (entry in entries.sortedBy { it.path }) {
            if (!isCanonicalDataPath(entry.path) || !seen.add(entry.path)) return null
            val encoded = encoder.encodeToString(entry.path.toByteArray(StandardCharsets.UTF_8))
            val size = entry.originalSize
            val hash = entry.originalSha256
            if (entry.hadOriginal) {
                if (size == null || size < 0L || hash == null ||
                    !hash.matches(Regex("[a-f0-9]{64}"))) return null
            } else if (size != null || hash != null) return null
            body.append(encoded).append('\t')
                .append(if (entry.hadOriginal) '1' else '0').append('\t')
                .append(size?.toString() ?: "-").append('\t')
                .append(hash ?: "-").append('\n')
        }
        val text = "$HEADER\n$VERSION\nPREPARED\n${entries.size}\n$body"
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        return bytes.takeIf { it.size <= MAX_BYTES }
    }

    fun decode(bytes: ByteArray): PortableDataTransactionJournal? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            return null
        }
        if (!text.endsWith("\n")) return null
        val lines = text.split('\n')
        if (lines.size < 5 || lines[0] != HEADER || lines[1] != VERSION ||
            lines[2] != "PREPARED") return null
        val count = lines[3].toIntOrNull() ?: return null
        if (count !in 0..MAX_ENTRIES || count.toString() != lines[3] ||
            lines.size != count + 5 || lines.last().isNotEmpty()) return null
        val entries = ArrayList<PortableDataTransactionEntry>(count)
        val seen = HashSet<String>()
        for (index in 0 until count) {
            val fields = lines[index + 4].split('\t')
            if (fields.size != 4 || fields[1] !in setOf("0", "1")) return null
            val hadOriginal = fields[1] == "1"
            val originalSize = if (hadOriginal) {
                fields[2].toLongOrNull()?.takeIf { it >= 0L && it.toString() == fields[2] } ?: return null
            } else {
                if (fields[2] != "-") return null
                null
            }
            val originalSha256 = if (hadOriginal) {
                fields[3].takeIf { it.matches(Regex("[a-f0-9]{64}")) } ?: return null
            } else {
                if (fields[3] != "-") return null
                null
            }
            val raw = try { decoder.decode(fields[0]) } catch (_: Exception) { return null }
            val path = try {
                StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw)).toString()
            } catch (_: Exception) { return null }
            if (encoder.encodeToString(raw) != fields[0] || !isCanonicalDataPath(path) ||
                !seen.add(path)) return null
            entries += PortableDataTransactionEntry(path, hadOriginal, originalSize, originalSha256)
        }
        val canonical = encode(entries) ?: return null
        if (!canonical.contentEquals(bytes)) return null
        return PortableDataTransactionJournal(entries)
    }

    private fun isCanonicalDataPath(path: String): Boolean {
        if (!path.startsWith("data/")) return false
        val parsed = PortableDataPathPolicy.parse(path.removePrefix("data/")) ?: return false
        return parsed.normalizedPath == path.removePrefix("data/")
    }
}
