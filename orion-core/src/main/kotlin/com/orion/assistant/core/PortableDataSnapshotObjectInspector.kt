package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest
import java.util.stream.Collectors

enum class PortableDataSnapshotObjectIssueCode {
    MISSING_OBJECT,
    CORRUPT_OBJECT,
    UNREFERENCED_OBJECT,
    INVALID_OBJECT_NAME,
    UNSAFE_OBJECT_ENTRY,
    TEMPORARY_OBJECT_ARTIFACT,
    TEMPORARY_MANIFEST_ARTIFACT,
    INVALID_MANIFEST,
    MANIFEST_HISTORY_INVALID,
    SCAN_LIMIT_REACHED,
    OBJECT_HASH_BUDGET_REACHED
}

data class PortableDataSnapshotObjectIssue(
    val code: PortableDataSnapshotObjectIssueCode,
    val relativePath: String,
    val expectedBytes: Long? = null,
    val actualBytes: Long? = null,
    val sha256: String? = null
)

enum class PortableDataSnapshotInspectionStatus {
    COMPLETE,
    STORE_MISSING,
    STORE_UNSAFE,
    HISTORY_INVALID,
    SCAN_INCOMPLETE,
    IO_FAILURE
}

data class PortableDataSnapshotInspectionReport(
    val status: PortableDataSnapshotInspectionStatus,
    val snapshotCount: Int,
    val referencedObjectCount: Int,
    val objectFileCount: Int,
    val verifiedObjectCount: Int,
    val referencedBytes: Long,
    val issues: List<PortableDataSnapshotObjectIssue>,
    val detail: String
) {
    val complete: Boolean get() = status == PortableDataSnapshotInspectionStatus.COMPLETE
    val hasIntegrityIssues: Boolean get() = issues.any {
        it.code == PortableDataSnapshotObjectIssueCode.MISSING_OBJECT ||
            it.code == PortableDataSnapshotObjectIssueCode.CORRUPT_OBJECT ||
            it.code == PortableDataSnapshotObjectIssueCode.INVALID_MANIFEST ||
            it.code == PortableDataSnapshotObjectIssueCode.MANIFEST_HISTORY_INVALID ||
            it.code == PortableDataSnapshotObjectIssueCode.UNSAFE_OBJECT_ENTRY
    }
}

/**
 * Bounded, read-only inspector for the immutable snapshot object store.
 * It never removes, repairs, renames or publishes files.
 */
class PortableDataSnapshotObjectInspector(rootDirectory: Path) {
    private val root = rootDirectory.toRealPath()
    private val snapshotRoot = root.resolve(".orion-snapshots")
    private val objectsRoot = snapshotRoot.resolve("objects")
    private val manifestsRoot = snapshotRoot.resolve("manifests")
    private val stagingRoot = root.resolve(".orion-staging")
    private val lock = PortableDataRootLock(root, stagingRoot)

    fun inspect(
        maxManifests: Int = 10_000,
        maxObjects: Int = 100_000,
        maxHashBytes: Long = 16L * 1024 * 1024 * 1024
    ): PortableDataSnapshotInspectionReport {
        if (maxManifests !in 1..10_000 || maxObjects !in 1..100_000 ||
            maxHashBytes !in 0..(64L * 1024 * 1024 * 1024)) {
            return report(PortableDataSnapshotInspectionStatus.SCAN_INCOMPLETE,
                0, 0, 0, 0, 0, emptyList(), "Inspection limits are invalid.")
        }
        return try {
            lock.acquire().use {
                if (!safeDirectory(snapshotRoot, root) ||
                    !safeDirectory(objectsRoot, snapshotRoot) ||
                    !safeDirectory(manifestsRoot, snapshotRoot)) {
                    return@use report(PortableDataSnapshotInspectionStatus.STORE_UNSAFE,
                        0, 0, 0, 0, 0, emptyList(), "Snapshot directories are missing or unsafe.")
                }
                val issues = mutableListOf<PortableDataSnapshotObjectIssue>()
                val manifestPaths = listChildren(manifestsRoot)
                    ?: return@use report(PortableDataSnapshotInspectionStatus.IO_FAILURE,
                        0, 0, 0, 0, 0, emptyList(), "Cannot enumerate manifest directory.")
                if (manifestPaths.size > maxManifests) return@use report(
                    PortableDataSnapshotInspectionStatus.SCAN_INCOMPLETE,
                    0, 0, 0, 0, 0,
                    listOf(issue(PortableDataSnapshotObjectIssueCode.SCAN_LIMIT_REACHED, ".orion-snapshots/manifests")),
                    "Manifest scan limit reached."
                )

                val manifests = mutableListOf<PortableDataVersionManifest>()
                var invalidManifest = false
                for (path in manifestPaths) {
                    val name = path.fileName.toString()
                    if (name.startsWith(".")) {
                        issues += issue(PortableDataSnapshotObjectIssueCode.TEMPORARY_MANIFEST_ARTIFACT,
                            ".orion-snapshots/manifests/$name")
                        continue
                    }
                    if (!name.matches(Regex("[a-f0-9]{32}\\.manifest")) || !safeFile(path, manifestsRoot)) {
                        invalidManifest = true
                        issues += issue(PortableDataSnapshotObjectIssueCode.INVALID_MANIFEST,
                            ".orion-snapshots/manifests/$name")
                        continue
                    }
                    val bytes = boundedRead(path, 1_048_576)
                    val manifest = bytes?.let { PortableDataVersionManifestCodec.decode(it) }
                    if (manifest == null || name != "${manifest.snapshotId}.manifest") {
                        invalidManifest = true
                        issues += issue(PortableDataSnapshotObjectIssueCode.INVALID_MANIFEST,
                            ".orion-snapshots/manifests/$name")
                    } else manifests += manifest
                }
                val ordered = manifests.sortedBy { it.generation }
                var historyValid = ordered.map { it.generation }.distinct().size == ordered.size &&
                    ordered.map { it.snapshotId }.distinct().size == ordered.size
                for (index in ordered.indices) {
                    val expectedParent = if (index == 0) null else ordered[index - 1].snapshotId
                    if (ordered[index].parentSnapshotId != expectedParent) historyValid = false
                }
                if (!historyValid) issues += issue(
                    PortableDataSnapshotObjectIssueCode.MANIFEST_HISTORY_INVALID,
                    ".orion-snapshots/manifests"
                )

                val references = linkedMapOf<String, Long>()
                var referencedBytes = 0L
                for (manifest in manifests) for ((_, expected) in manifest.files) {
                    val prior = references.putIfAbsent(expected.sha256, expected.sizeBytes)
                    if (prior != null && prior != expected.sizeBytes) {
                        issues += PortableDataSnapshotObjectIssue(
                            PortableDataSnapshotObjectIssueCode.CORRUPT_OBJECT,
                            ".orion-snapshots/objects/${expected.sha256}.blob",
                            prior, expected.sizeBytes, expected.sha256
                        )
                    }
                    if (prior == null) referencedBytes = safeAdd(referencedBytes, expected.sizeBytes)
                        ?: return@use report(PortableDataSnapshotInspectionStatus.SCAN_INCOMPLETE,
                            manifests.size, references.size, 0, 0, referencedBytes, issues,
                            "Referenced byte counter overflow.")
                }
                val objectPaths = listChildren(objectsRoot)
                    ?: return@use report(PortableDataSnapshotInspectionStatus.IO_FAILURE,
                        manifests.size, references.size, 0, 0, referencedBytes, issues,
                        "Cannot enumerate object directory.")
                if (objectPaths.size > maxObjects) return@use report(
                    PortableDataSnapshotInspectionStatus.SCAN_INCOMPLETE,
                    manifests.size, references.size, 0, 0, referencedBytes,
                    issues + issue(PortableDataSnapshotObjectIssueCode.SCAN_LIMIT_REACHED, ".orion-snapshots/objects"),
                    "Object scan limit reached."
                )
                val byHash = linkedMapOf<String, Path>()
                for (path in objectPaths) {
                    val name = path.fileName.toString()
                    when {
                        name.startsWith(".") -> issues += issue(
                            PortableDataSnapshotObjectIssueCode.TEMPORARY_OBJECT_ARTIFACT,
                            ".orion-snapshots/objects/$name")
                        !name.matches(Regex("[a-f0-9]{64}\\.blob")) ->
                            issues += issue(PortableDataSnapshotObjectIssueCode.INVALID_OBJECT_NAME,
                                ".orion-snapshots/objects/$name")
                        !safeFile(path, objectsRoot) ->
                            issues += issue(PortableDataSnapshotObjectIssueCode.UNSAFE_OBJECT_ENTRY,
                                ".orion-snapshots/objects/$name")
                        else -> byHash[name.removeSuffix(".blob")] = path
                    }
                }
                var hashedBytes = 0L
                var verified = 0
                for ((hash, expectedSize) in references) {
                    val path = byHash[hash]
                    if (path == null) {
                        issues += PortableDataSnapshotObjectIssue(
                            PortableDataSnapshotObjectIssueCode.MISSING_OBJECT,
                            ".orion-snapshots/objects/$hash.blob", expectedSize, null, hash)
                        continue
                    }
                    val actualSize = runCatching { Files.size(path) }.getOrNull()
                    if (actualSize != expectedSize) {
                        issues += PortableDataSnapshotObjectIssue(
                            PortableDataSnapshotObjectIssueCode.CORRUPT_OBJECT,
                            ".orion-snapshots/objects/$hash.blob", expectedSize, actualSize, hash)
                        continue
                    }
                    if (expectedSize > maxHashBytes - hashedBytes) {
                        issues += issue(PortableDataSnapshotObjectIssueCode.OBJECT_HASH_BUDGET_REACHED,
                            ".orion-snapshots/objects/$hash.blob")
                        return@use report(PortableDataSnapshotInspectionStatus.SCAN_INCOMPLETE,
                            manifests.size, references.size, objectPaths.size, verified,
                            referencedBytes, issues, "Hash verification byte budget reached.")
                    }
                    val actualHash = hashFile(path, expectedSize)
                    hashedBytes += expectedSize
                    if (actualHash != hash) issues += PortableDataSnapshotObjectIssue(
                        PortableDataSnapshotObjectIssueCode.CORRUPT_OBJECT,
                        ".orion-snapshots/objects/$hash.blob", expectedSize, actualSize, hash)
                    else verified++
                }
                for (hash in byHash.keys) if (hash !in references) {
                    val path = byHash.getValue(hash)
                    issues += PortableDataSnapshotObjectIssue(
                        PortableDataSnapshotObjectIssueCode.UNREFERENCED_OBJECT,
                        ".orion-snapshots/objects/$hash.blob",
                        actualBytes = runCatching { Files.size(path) }.getOrNull(), sha256 = hash)
                }
                val status = when {
                    !historyValid || invalidManifest -> PortableDataSnapshotInspectionStatus.HISTORY_INVALID
                    issues.any { it.code == PortableDataSnapshotObjectIssueCode.UNSAFE_OBJECT_ENTRY } ->
                        PortableDataSnapshotInspectionStatus.STORE_UNSAFE
                    else -> PortableDataSnapshotInspectionStatus.COMPLETE
                }
                report(status, manifests.size, references.size, objectPaths.size, verified,
                    referencedBytes, issues.sortedWith(compareBy<PortableDataSnapshotObjectIssue> { it.code.name }
                        .thenBy { it.relativePath }),
                    "Read-only inspection completed; no files were changed.")
            }
        } catch (_: Exception) {
            report(PortableDataSnapshotInspectionStatus.IO_FAILURE, 0, 0, 0, 0, 0,
                emptyList(), "Inspection failed without modifying snapshot storage.")
        }
    }

    private fun listChildren(dir: Path): List<Path>? = runCatching {
        Files.list(dir).use { stream -> stream.collect(Collectors.toList()) }
    }.getOrNull()

    private fun boundedRead(path: Path, max: Int): ByteArray? {
        if (!safeFile(path, manifestsRoot)) return null
        val size = runCatching { Files.size(path) }.getOrNull() ?: return null
        if (size !in 1..max.toLong()) return null
        return runCatching { Files.readAllBytes(path) }.getOrNull()?.takeIf { it.size.toLong() == size }
    }

    /** Hashes no more than the manifest-declared size; external growth cannot bypass scan budgets. */
    private fun hashFile(path: Path, expectedSize: Long): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        return runCatching {
            Files.newInputStream(path).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    if (total > expectedSize - count) return null
                    digest.update(buffer, 0, count)
                    total += count
                }
            }
            if (total != expectedSize) null
            else digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    private fun safeDirectory(path: Path, parent: Path): Boolean =
        !Files.isSymbolicLink(path) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) &&
            runCatching { path.toRealPath().startsWith(parent.toRealPath()) }.getOrDefault(false)

    private fun safeFile(path: Path, parent: Path): Boolean =
        !Files.isSymbolicLink(path) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            runCatching { path.toRealPath().startsWith(parent.toRealPath()) }.getOrDefault(false)

    private fun issue(code: PortableDataSnapshotObjectIssueCode, path: String) =
        PortableDataSnapshotObjectIssue(code, path)

    private fun report(status: PortableDataSnapshotInspectionStatus, snapshots: Int,
        refs: Int, objects: Int, verified: Int, bytes: Long,
        issues: List<PortableDataSnapshotObjectIssue>, detail: String) =
        PortableDataSnapshotInspectionReport(status, snapshots, refs, objects, verified, bytes, issues, detail)

    private fun safeAdd(a: Long, b: Long): Long? =
        if (a < 0L || b < 0L || a > Long.MAX_VALUE - b) null else a + b
}
