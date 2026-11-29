package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64

/** Immutable description of one logical snapshot; it contains metadata, not file bytes. */
data class PortableDataVersionManifest(
    val snapshotId: String,
    val generation: Long,
    val createdAtEpochMillis: Long,
    val parentSnapshotId: String?,
    val files: Map<String, PortableDataExpectedFile>
) {
    val totalBytes: Long
        get() = files.values.fold(0L) { total, file -> Math.addExact(total, file.sizeBytes) }
}

/**
 * Canonical deterministic snapshot manifest codec.
 * Encoding is not authentication: sign the resulting bytes or store them inside
 * a verified signed bundle before treating this manifest as trusted.
 */
object PortableDataVersionManifestCodec {
    private const val HEADER = "ORION-DATA-SNAPSHOT"
    private const val VERSION = "1"
    private const val MAX_ENTRIES = 4096
    private const val MAX_BYTES = 1_048_576
    private val idPattern = Regex("[a-f0-9]{32}")
    private val hashPattern = Regex("[a-f0-9]{64}")
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun encode(manifest: PortableDataVersionManifest): ByteArray? {
        if (!idPattern.matches(manifest.snapshotId) ||
            manifest.generation <= 0L || manifest.createdAtEpochMillis <= 0L ||
            (manifest.parentSnapshotId != null &&
                (!idPattern.matches(manifest.parentSnapshotId) ||
                    manifest.parentSnapshotId == manifest.snapshotId)) ||
            manifest.files.size > MAX_ENTRIES) return null
        val body = StringBuilder()
        var totalBytes = 0L
        for ((path, expected) in manifest.files.toSortedMap()) {
            val parsed = parseCanonicalPath(path) ?: return null
            if (expected.sizeBytes < 0L || expected.sizeBytes > parsed.area.maxEntryBytes ||
                !hashPattern.matches(expected.sha256) ||
                totalBytes > PortableDataPathPolicy.MAX_BUNDLE_BYTES - expected.sizeBytes) return null
            totalBytes += expected.sizeBytes
            body.append(encoder.encodeToString(path.toByteArray(StandardCharsets.UTF_8)))
                .append('\t').append(expected.sizeBytes)
                .append('\t').append(expected.sha256).append('\n')
        }
        val parent = manifest.parentSnapshotId ?: "-"
        val bytes = buildString {
            append(HEADER).append('\n').append(VERSION).append('\n')
            append(manifest.snapshotId).append('\n')
            append(manifest.generation).append('\n')
            append(manifest.createdAtEpochMillis).append('\n')
            append(parent).append('\n')
            append(manifest.files.size).append('\n')
            append(body)
        }.toByteArray(StandardCharsets.UTF_8)
        return bytes.takeIf { it.size <= MAX_BYTES }
    }

    fun decode(bytes: ByteArray): PortableDataVersionManifest? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) { return null }
        if (!text.endsWith("\n")) return null
        val lines = text.split('\n')
        if (lines.size < 8 || lines[0] != HEADER || lines[1] != VERSION ||
            lines.last().isNotEmpty()) return null
        val id = lines[2].takeIf { idPattern.matches(it) } ?: return null
        val generation = lines[3].toLongOrNull()
            ?.takeIf { it > 0L && it.toString() == lines[3] } ?: return null
        val createdAt = lines[4].toLongOrNull()
            ?.takeIf { it > 0L && it.toString() == lines[4] } ?: return null
        val parent = lines[5].let { if (it == "-") null else it }
        if (parent != null && (!idPattern.matches(parent) || parent == id)) return null
        val count = lines[6].toIntOrNull()
            ?.takeIf { it in 0..MAX_ENTRIES && it.toString() == lines[6] } ?: return null
        if (lines.size != count + 8) return null
        val files = linkedMapOf<String, PortableDataExpectedFile>()
        var previous: String? = null
        for (index in 0 until count) {
            val fields = lines[index + 7].split('\t')
            if (fields.size != 3) return null
            val rawPath = try { decoder.decode(fields[0]) } catch (_: Exception) { return null }
            if (encoder.encodeToString(rawPath) != fields[0]) return null
            val path = try {
                StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(rawPath)).toString()
            } catch (_: Exception) { return null }
            if (parseCanonicalPath(path) == null || (previous != null && previous >= path)) return null
            previous = path
            val size = fields[1].toLongOrNull()
                ?.takeIf { it >= 0L && it.toString() == fields[1] } ?: return null
            val hash = fields[2].takeIf { hashPattern.matches(it) } ?: return null
            files[path] = PortableDataExpectedFile(size, hash)
        }
        val manifest = PortableDataVersionManifest(id, generation, createdAt, parent, files.toSortedMap())
        if (runCatching { manifest.totalBytes }.getOrNull() == null) return null
        return manifest.takeIf { encode(it)?.contentEquals(bytes) == true }
    }

    private fun parseCanonicalPath(path: String): PortableDataPath? {
        if (!path.startsWith("data/")) return null
        val parsed = PortableDataPathPolicy.parse(path.removePrefix("data/")) ?: return null
        return parsed.takeIf { it.normalizedPath == path }
    }
}
