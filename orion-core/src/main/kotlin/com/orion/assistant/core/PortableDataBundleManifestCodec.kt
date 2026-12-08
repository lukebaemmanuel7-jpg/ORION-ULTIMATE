package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

data class PortableDataBundleEntry(
    val path: String,
    val sizeBytes: Long,
    val sha256: String
)

data class PortableDataBundleManifest(
    val bundleId: String,
    val createdAtEpochMillis: Long,
    val entries: List<PortableDataBundleEntry>
)

/**
 * Small deterministic, dependency-free manifest codec for a future data/ bundle.
 *
 * The manifest authenticates nothing by itself. Entry hashes detect accidental
 * corruption only when the manifest is trusted through a separate mechanism.
 */
object PortableDataBundleManifestCodec {
    const val FORMAT_VERSION = 1
    const val MAX_MANIFEST_BYTES = 1024 * 1024
    const val MAX_ENTRIES = 4096
    private const val HEADER = "ORION-DATA-BUNDLE"
    private const val HASH_PATTERN = "[a-f0-9]{64}"
    private const val ID_PATTERN = "[a-f0-9]{32}"
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun encode(manifest: PortableDataBundleManifest): ByteArray {
        validate(manifest)
        val sorted = manifest.entries.sortedBy { it.path }
        val output = StringBuilder()
        output.append(HEADER).append('\n')
        output.append(FORMAT_VERSION).append('\n')
        output.append(manifest.bundleId).append('\n')
        output.append(manifest.createdAtEpochMillis).append('\n')
        output.append(sorted.size).append('\n')
        sorted.forEach { entry ->
            val path = encoder.encodeToString(entry.path.toByteArray(StandardCharsets.UTF_8))
            output.append(path).append('\t')
                .append(entry.sizeBytes).append('\t')
                .append(entry.sha256).append('\n')
        }
        val bytes = output.toString().toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= MAX_MANIFEST_BYTES) { "Manifest exceeds 1 MiB." }
        return bytes
    }

    fun decode(bytes: ByteArray): PortableDataBundleManifest? {
        if (bytes.isEmpty() || bytes.size > MAX_MANIFEST_BYTES) return null
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            return null
        }
        if (!text.endsWith('\n')) return null
        val lines = text.dropLast(1).split('\n')
        if (lines.size < 5 || lines[0] != HEADER || lines[1] != FORMAT_VERSION.toString()) return null
        val id = lines[2]
        if (!id.matches(Regex(ID_PATTERN))) return null
        val created = lines[3].toLongOrNull()?.takeIf { it > 0L } ?: return null
        if (created.toString() != lines[3]) return null
        val count = lines[4].toIntOrNull()?.takeIf { it in 0..MAX_ENTRIES } ?: return null
        if (count.toString() != lines[4]) return null
        if (lines.size != 5 + count) return null

        val entries = ArrayList<PortableDataBundleEntry>(count)
        for (index in 0 until count) {
            val fields = lines[index + 5].split('\t')
            if (fields.size != 3) return null
            val pathBytes = try { decoder.decode(fields[0]) } catch (_: Exception) { return null }
            val path = try {
                StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(pathBytes)).toString()
            } catch (_: Exception) { return null }
            if (encoder.encodeToString(path.toByteArray(StandardCharsets.UTF_8)) != fields[0]) return null
            val size = fields[1].toLongOrNull()?.takeIf { it >= 0L } ?: return null
            if (size.toString() != fields[1]) return null
            val hash = fields[2]
            if (!hash.matches(Regex(HASH_PATTERN))) return null
            entries += PortableDataBundleEntry(path, size, hash)
        }
        val result = PortableDataBundleManifest(id, created, entries)
        return runCatching { validate(result) }.getOrNull()?.let { result }
    }

    private fun validate(manifest: PortableDataBundleManifest) {
        require(manifest.bundleId.matches(Regex(ID_PATTERN))) { "Invalid bundle id." }
        require(manifest.createdAtEpochMillis > 0L) { "Invalid creation timestamp." }
        require(manifest.entries.size <= MAX_ENTRIES) { "Too many bundle entries." }
        val seen = HashSet<String>()
        var total = 0L
        manifest.entries.forEach { entry ->
            val parsed = PortableDataPathPolicy.parse(entry.path)
                ?: throw IllegalArgumentException("Invalid portable data path: ${entry.path}")
            require(entry.sizeBytes >= 0L && entry.sizeBytes <= parsed.area.maxEntryBytes) {
                "Entry exceeds its area quota: ${entry.path}"
            }
            require(entry.sha256.matches(Regex(HASH_PATTERN))) { "Invalid SHA-256 for ${entry.path}." }
            val portableKey = parsed.normalizedPath.lowercase(Locale.ROOT)
            require(seen.add(portableKey)) { "Duplicate or case-colliding path: ${entry.path}" }
            require(total <= PortableDataPathPolicy.MAX_BUNDLE_BYTES - entry.sizeBytes) {
                "Bundle exceeds its total uncompressed quota."
            }
            total += entry.sizeBytes
        }
    }
}
