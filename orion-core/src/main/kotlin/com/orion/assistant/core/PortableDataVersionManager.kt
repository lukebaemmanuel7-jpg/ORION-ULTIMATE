package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

/**
 * Immutable description of one logical snapshot of portable data/.
 *
 * versionId is the SHA-256 of the canonical encoded snapshot body. It is a
 * content identifier, not a signature or proof of origin.
 */
data class PortableDataVersionSnapshot(
    val versionId: String,
    val generation: Long,
    val createdAtEpochMillis: Long,
    val parentVersionId: String?,
    val files: Map<String, PortableDataExpectedFile>,
    val pinned: Boolean = false
)

data class PortableDataVersionDiff(
    val fromVersionId: String,
    val toVersionId: String,
    val added: List<String>,
    val modified: List<String>,
    val removed: List<String>,
    val unchangedCount: Int
)

enum class PortableDataVersionStatus {
    VALID,
    EMPTY_HISTORY,
    INVALID_HISTORY,
    INVALID_RETENTION_POLICY
}

data class PortableDataRetentionPolicy(
    val maxVersions: Int = 20,
    val minimumAgeToKeepMillis: Long = 7L * 24 * 60 * 60 * 1000,
    val nowEpochMillis: Long
)

data class PortableDataRetentionPlan(
    val status: PortableDataVersionStatus,
    val retainedVersionIds: List<String>,
    /** Suggestions only. This planner never deletes or mutates snapshot data. */
    val eligibleForPruning: List<String>,
    val reasons: List<String>
) {
    val hasPruneCandidates: Boolean get() = eligibleForPruning.isNotEmpty()
}

/**
 * Deterministic codec and pure planning utilities for immutable data snapshots.
 *
 * No filesystem access, deletion, key management, signing, or automatic
 * retention execution occurs here. Authenticate the manifest separately with
 * PortableDataTrustedIndexEnvelope or another explicitly trusted mechanism.
 */
object PortableDataVersionManager {
    private const val HEADER = "ORION-DATA-VERSION"
    private const val FORMAT_VERSION = "1"
    private const val MAX_SNAPSHOT_BYTES = 1_048_576
    private const val MAX_ENTRIES = 4096
    private val hashPattern = Regex("[a-f0-9]{64}")
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    /**
     * Creates a snapshot identity from canonical content. The ID is stable for
     * the same generation, timestamp, parent, pin state and file fingerprints.
     */
    fun createSnapshot(
        generation: Long,
        createdAtEpochMillis: Long,
        parentVersionId: String?,
        files: Map<String, PortableDataExpectedFile>,
        pinned: Boolean = false
    ): PortableDataVersionSnapshot? {
        if (!validFields(generation, createdAtEpochMillis, parentVersionId, files)) return null
        val provisional = PortableDataVersionSnapshot(
            versionId = "0".repeat(64),
            generation = generation,
            createdAtEpochMillis = createdAtEpochMillis,
            parentVersionId = parentVersionId,
            files = files.toSortedMap(),
            pinned = pinned
        )
        val body = encodeBody(provisional) ?: return null
        return provisional.copy(versionId = sha256(body))
    }

    /** Encodes a snapshot only if its supplied content identifier is correct. */
    fun encode(snapshot: PortableDataVersionSnapshot): ByteArray? {
        if (!validFields(
                snapshot.generation, snapshot.createdAtEpochMillis,
                snapshot.parentVersionId, snapshot.files
            )) return null
        val body = encodeBody(snapshot) ?: return null
        if (!hashPattern.matches(snapshot.versionId) || sha256(body) != snapshot.versionId) return null
        val result = body + "ID\t${snapshot.versionId}\n".toByteArray(StandardCharsets.UTF_8)
        return result.takeIf { it.size <= MAX_SNAPSHOT_BYTES }
    }

    fun decode(bytes: ByteArray): PortableDataVersionSnapshot? {
        if (bytes.isEmpty() || bytes.size > MAX_SNAPSHOT_BYTES) return null
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) { return null }
        if (!text.endsWith("\n")) return null
        val lines = text.dropLast(1).split('\n')
        if (lines.size < 7 || lines[0] != HEADER || lines[1] != FORMAT_VERSION) return null
        val generation = canonicalLong(lines[2])?.takeIf { it > 0L } ?: return null
        val created = canonicalLong(lines[3])?.takeIf { it > 0L } ?: return null
        val parent = lines[4].takeIf { it != "-" }
        if (parent != null && !hashPattern.matches(parent)) return null
        if (lines[5] != "0" && lines[5] != "1") return null
        val pinned = lines[5] == "1"
        val count = lines[6].toIntOrNull()?.takeIf { it in 0..MAX_ENTRIES } ?: return null
        if (count.toString() != lines[6] || lines.size != 8 + count) return null

        val files = linkedMapOf<String, PortableDataExpectedFile>()
        var previous: String? = null
        for (index in 0 until count) {
            val fields = lines[7 + index].split('\t')
            if (fields.size != 3) return null
            val rawPath = try { decoder.decode(fields[0]) } catch (_: Exception) { return null }
            val path = try {
                StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(rawPath)).toString()
            } catch (_: Exception) { return null }
            if (encoder.encodeToString(rawPath) != fields[0] || !canonicalDataPath(path)) return null
            if (previous != null && previous >= path) return null
            previous = path
            val size = canonicalLong(fields[1])?.takeIf { it >= 0L } ?: return null
            val digest = fields[2].takeIf { hashPattern.matches(it) } ?: return null
            files[path] = PortableDataExpectedFile(size, digest)
        }
        val idLine = lines.last().split('\t')
        if (idLine.size != 2 || idLine[0] != "ID" || !hashPattern.matches(idLine[1])) return null
        val snapshot = PortableDataVersionSnapshot(
            idLine[1], generation, created, parent, files.toSortedMap(), pinned
        )
        val canonical = encode(snapshot) ?: return null
        return snapshot.takeIf { canonical.contentEquals(bytes) }
    }

    fun diff(
        older: PortableDataVersionSnapshot,
        newer: PortableDataVersionSnapshot
    ): PortableDataVersionDiff? {
        if (older.versionId == newer.versionId ||
            !isValidSnapshot(older) || !isValidSnapshot(newer) ||
            newer.generation <= older.generation) return null
        val oldPaths = older.files.keys
        val newPaths = newer.files.keys
        val added = (newPaths - oldPaths).sorted()
        val removed = (oldPaths - newPaths).sorted()
        val common = oldPaths intersect newPaths
        val modified = common.filter { older.files[it] != newer.files[it] }.sorted()
        val unchanged = common.size - modified.size
        return PortableDataVersionDiff(
            older.versionId, newer.versionId, added, modified, removed, unchanged
        )
    }

    /**
     * Computes a conservative retention proposal. Newest, pinned, and versions
     * younger than minimumAgeToKeepMillis are retained even if this exceeds
     * maxVersions. Prune candidates are informational only and require a
     * separate explicit authorization and a transactional deletion engine.
     */
    fun planRetention(
        history: List<PortableDataVersionSnapshot>,
        policy: PortableDataRetentionPolicy
    ): PortableDataRetentionPlan {
        if (policy.maxVersions !in 1..10_000 || policy.minimumAgeToKeepMillis < 0L ||
            policy.nowEpochMillis <= 0L) {
            return PortableDataRetentionPlan(
                PortableDataVersionStatus.INVALID_RETENTION_POLICY,
                emptyList(), emptyList(), listOf("Retention policy values are outside supported bounds.")
            )
        }
        if (history.isEmpty()) return PortableDataRetentionPlan(
            PortableDataVersionStatus.EMPTY_HISTORY, emptyList(), emptyList(),
            listOf("No snapshot versions are available.")
        )
        if (history.any { !isValidSnapshot(it) } ||
            history.map { it.versionId }.distinct().size != history.size ||
            history.map { it.generation }.distinct().size != history.size ||
            history.zipWithNext().any { (a, b) -> a.generation >= b.generation }) {
            return PortableDataRetentionPlan(
                PortableDataVersionStatus.INVALID_HISTORY, emptyList(), emptyList(),
                listOf("History must contain valid unique snapshots in strictly increasing generation order.")
            )
        }

        val cutoff = if (policy.nowEpochMillis < policy.minimumAgeToKeepMillis) 0L
            else policy.nowEpochMillis - policy.minimumAgeToKeepMillis
        val keep = linkedSetOf<String>()
        history.takeLast(policy.maxVersions).forEach { keep += it.versionId }
        history.filter {
            it.pinned || it.createdAtEpochMillis >= cutoff || it == history.last()
        }.forEach { keep += it.versionId }

        val prunable = history.map { it.versionId }.filterNot { it in keep }
        return PortableDataRetentionPlan(
            PortableDataVersionStatus.VALID,
            history.map { it.versionId }.filter { it in keep },
            prunable,
            listOf(
                "Newest versions, pinned versions and versions inside the minimum retention age are retained.",
                "Prune candidates are proposals only; no files or snapshots were deleted."
            )
        )
    }

    private fun isValidSnapshot(snapshot: PortableDataVersionSnapshot): Boolean =
        encode(snapshot) != null

    private fun validFields(
        generation: Long,
        createdAt: Long,
        parent: String?,
        files: Map<String, PortableDataExpectedFile>
    ): Boolean {
        if (generation <= 0L || createdAt <= 0L || files.size > MAX_ENTRIES) return false
        if (parent != null && !hashPattern.matches(parent)) return false
        var total = 0L
        for ((path, expected) in files) {
            if (!canonicalDataPath(path) || expected.sizeBytes < 0L ||
                !hashPattern.matches(expected.sha256)) return false
            val parsed = PortableDataPathPolicy.parse(path.removePrefix("data/")) ?: return false
            if (expected.sizeBytes > parsed.area.maxEntryBytes ||
                total > PortableDataPathPolicy.MAX_BUNDLE_BYTES - expected.sizeBytes) return false
            total += expected.sizeBytes
        }
        return true
    }

    private fun encodeBody(snapshot: PortableDataVersionSnapshot): ByteArray? {
        if (snapshot.files.size > MAX_ENTRIES) return null
        val out = StringBuilder()
        out.append(HEADER).append('\n')
            .append(FORMAT_VERSION).append('\n')
            .append(snapshot.generation).append('\n')
            .append(snapshot.createdAtEpochMillis).append('\n')
            .append(snapshot.parentVersionId ?: "-").append('\n')
            .append(if (snapshot.pinned) "1" else "0").append('\n')
            .append(snapshot.files.size).append('\n')
        for ((path, expected) in snapshot.files.toSortedMap()) {
            if (!canonicalDataPath(path) || expected.sizeBytes < 0L ||
                !hashPattern.matches(expected.sha256)) return null
            out.append(encoder.encodeToString(path.toByteArray(StandardCharsets.UTF_8)))
                .append('\t').append(expected.sizeBytes).append('\t')
                .append(expected.sha256).append('\n')
        }
        val bytes = out.toString().toByteArray(StandardCharsets.UTF_8)
        return bytes.takeIf { it.size <= MAX_SNAPSHOT_BYTES }
    }

    private fun canonicalDataPath(path: String): Boolean {
        if (!path.startsWith("data/")) return false
        val parsed = PortableDataPathPolicy.parse(path.removePrefix("data/")) ?: return false
        return parsed.normalizedPath == path.removePrefix("data/")
    }

    private fun canonicalLong(value: String): Long? =
        value.toLongOrNull()?.takeIf { it >= 0L && it.toString() == value }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
