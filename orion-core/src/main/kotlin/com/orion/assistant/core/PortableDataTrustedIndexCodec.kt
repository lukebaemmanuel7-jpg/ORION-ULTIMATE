package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Deterministic, strict codec for an expected-file index used by integrity audits.
 *
 * This codec provides canonical encoding and corruption detection through strict
 * parsing; it does NOT authenticate the index. Callers must obtain these bytes
 * from a protected local store or verify an external signature before trusting it.
 */
object PortableDataTrustedIndexCodec {
    private const val HEADER = "ORION-DATA-INDEX"
    private const val VERSION = "1"
    private const val MAX_ENTRIES = 4096
    private const val MAX_BYTES = 1_048_576
    private val hashPattern = Regex("[a-f0-9]{64}")
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun encode(files: Map<String, PortableDataExpectedFile>): ByteArray? {
        if (files.size > MAX_ENTRIES) return null
        val body = StringBuilder()
        for ((path, expected) in files.toSortedMap()) {
            if (!isCanonicalPath(path) || expected.sizeBytes < 0L ||
                !hashPattern.matches(expected.sha256)) return null
            val encodedPath = encoder.encodeToString(path.toByteArray(StandardCharsets.UTF_8))
            body.append(encodedPath).append('\t')
                .append(expected.sizeBytes).append('\t')
                .append(expected.sha256).append('\n')
        }
        val result = "$HEADER\n$VERSION\n${files.size}\n$body".toByteArray(StandardCharsets.UTF_8)
        return result.takeIf { it.size <= MAX_BYTES }
    }

    fun decode(bytes: ByteArray): Map<String, PortableDataExpectedFile>? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) { return null }
        if (!text.endsWith("\n")) return null
        val lines = text.split('\n')
        if (lines.size < 4 || lines[0] != HEADER || lines[1] != VERSION) return null
        val count = lines[2].toIntOrNull() ?: return null
        if (count !in 0..MAX_ENTRIES || count.toString() != lines[2] ||
            lines.size != count + 4 || lines.last().isNotEmpty()) return null

        val result = linkedMapOf<String, PortableDataExpectedFile>()
        var previousPath: String? = null
        for (i in 0 until count) {
            val fields = lines[i + 3].split('\t')
            if (fields.size != 3) return null
            val raw = try { decoder.decode(fields[0]) } catch (_: Exception) { return null }
            val path = try {
                StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw)).toString()
            } catch (_: Exception) { return null }
            if (encoder.encodeToString(raw) != fields[0] || !isCanonicalPath(path)) return null
            if (previousPath != null && previousPath >= path) return null
            previousPath = path
            val size = fields[1].toLongOrNull()
                ?.takeIf { it >= 0L && it.toString() == fields[1] } ?: return null
            val hash = fields[2].takeIf { hashPattern.matches(it) } ?: return null
            if (result.put(path, PortableDataExpectedFile(size, hash)) != null) return null
        }
        val canonical = encode(result) ?: return null
        if (!canonical.contentEquals(bytes)) return null
        return result.toSortedMap()
    }

    private fun isCanonicalPath(path: String): Boolean {
        if (!path.startsWith("data/")) return false
        val parsed = PortableDataPathPolicy.parse(path.removePrefix("data/")) ?: return false
        return parsed.normalizedPath == path.removePrefix("data/")
    }
}
