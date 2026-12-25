package com.orion.assistant.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

enum class PortableDataSnapshotStatus {
    CREATED,
    DATA_ROOT_MISSING,
    INVALID_DATA_TREE,
    QUOTA_EXCEEDED,
    SNAPSHOT_STORE_UNSAFE,
    SNAPSHOT_HISTORY_INVALID,
    SOURCE_CHANGED_DURING_CAPTURE,
    OBJECT_STORE_CORRUPT,
    ATOMIC_COMMIT_UNAVAILABLE,
    IO_FAILURE
}

data class PortableDataSnapshotResult(
    val status: PortableDataSnapshotStatus,
    val manifest: PortableDataVersionManifest? = null,
    val objectCountCreated: Int = 0,
    val objectCountReused: Int = 0,
    val orphanObjectIds: List<String> = emptyList(),
    val detail: String,
    /** Deterministic incremental plan audited against the verified previous snapshot. */
    val incrementalPlan: PortableDataIncrementalBackupPlan? = null
) {
    val created: Boolean get() = status == PortableDataSnapshotStatus.CREATED
}

/**
 * JVM snapshot store for ORION's portable data/.
 *
 * Snapshot capture holds the same root lock used by import publication, scans
 * only canonical regular files, writes immutable SHA-256-addressed objects,
 * verifies every existing object before reuse, and publishes the manifest last
 * using ATOMIC_MOVE. A failed capture can leave harmless unreferenced objects;
 * this implementation deliberately never garbage-collects them.
 *
 * This is a local filesystem adapter, not Android SAF. The root must be private
 * to ORION and all writers must cooperate with PortableDataRootLock. Advisory
 * locking cannot make hostile external writers safe or provide a power-loss
 * guarantee on every filesystem. Manifests are not signed by this class.
 */
class PortableDataSnapshotStore(rootDirectory: Path) {
    private val root: Path
    private val dataRoot: Path
    private val stagingRoot: Path
    private val snapshotRoot: Path
    private val objectsRoot: Path
    private val manifestsRoot: Path
    private val rootLock: PortableDataRootLock

    init {
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        dataRoot = root.resolve("data")
        stagingRoot = root.resolve(".orion-staging")
        snapshotRoot = root.resolve(".orion-snapshots")
        ensureDirectory(root, stagingRoot)
        ensureDirectory(root, snapshotRoot)
        objectsRoot = snapshotRoot.resolve("objects")
        manifestsRoot = snapshotRoot.resolve("manifests")
        ensureDirectory(snapshotRoot, objectsRoot)
        ensureDirectory(snapshotRoot, manifestsRoot)
        rootLock = PortableDataRootLock(root, stagingRoot)
    }

    fun createSnapshot(
        createdAtEpochMillis: Long,
        maxEntries: Int = 4096,
        maxTotalBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES
    ): PortableDataSnapshotResult {
        if (createdAtEpochMillis <= 0L || maxEntries !in 1..4096 ||
            maxTotalBytes !in 1..PortableDataPathPolicy.MAX_BUNDLE_BYTES) {
            return failure(PortableDataSnapshotStatus.QUOTA_EXCEEDED, "Snapshot limits or timestamp are invalid.")
        }
        return try {
            rootLock.acquire().use {
                verifyStoreDirectories()
                if (!Files.exists(dataRoot, LinkOption.NOFOLLOW_LINKS)) {
                    return@use failure(PortableDataSnapshotStatus.DATA_ROOT_MISSING, "Portable data/ does not exist.")
                }
                if (Files.isSymbolicLink(dataRoot) ||
                    !Files.isDirectory(dataRoot, LinkOption.NOFOLLOW_LINKS)) {
                    return@use failure(PortableDataSnapshotStatus.INVALID_DATA_TREE, "data/ is not a safe directory.")
                }

                val sources = scanSources(maxEntries, maxTotalBytes)
                    ?: return@use failure(PortableDataSnapshotStatus.INVALID_DATA_TREE,
                        "The data tree contains a symlink, non-regular entry, invalid path or unreadable node.")
                if (sources.size > maxEntries) return@use failure(
                    PortableDataSnapshotStatus.QUOTA_EXCEEDED, "Snapshot entry count exceeded."
                )
                val total = sources.fold(0L) { acc, item ->
                    if (acc > maxTotalBytes - item.size) return@use failure(
                        PortableDataSnapshotStatus.QUOTA_EXCEEDED, "Snapshot total byte budget exceeded."
                    )
                    acc + item.size
                }

                val history = readHistory()
                    ?: return@use failure(PortableDataSnapshotStatus.SNAPSHOT_HISTORY_INVALID,
                        "An existing snapshot manifest is invalid; refusing to extend history.")
                val generation = (history.maxOfOrNull { it.generation } ?: 0L) + 1L
                if (generation <= 0L) return@use failure(
                    PortableDataSnapshotStatus.SNAPSHOT_HISTORY_INVALID, "Snapshot generation overflow."
                )
                val previous = history.maxByOrNull { it.generation }
                // Never trust an incremental baseline until every referenced object is re-hashed.
                if (previous != null && !previous.files.all { (_, expectedFile) ->
                    val objectPath = objectsRoot.resolve(expectedFile.sha256 + ".blob")
                    isSafeRegularFile(objectPath, objectsRoot) &&
                        verifyFile(objectPath, expectedFile.sizeBytes, expectedFile.sha256)
                }) return@use failure(
                    PortableDataSnapshotStatus.OBJECT_STORE_CORRUPT,
                    "Latest snapshot cannot be trusted as an incremental baseline; no new manifest was published."
                )
                val parent = previous?.snapshotId
                val snapshotId = randomId()
                val expected = linkedMapOf<String, PortableDataExpectedFile>()
                val orphanIds = mutableListOf<String>()
                var createdObjects = 0
                var reusedObjects = 0

                for (source in sources) {
                    val captured = captureObject(source)
                    when (captured.status) {
                        CaptureStatus.CHANGED -> return@use PortableDataSnapshotResult(
                            PortableDataSnapshotStatus.SOURCE_CHANGED_DURING_CAPTURE,
                            objectCountCreated = createdObjects,
                            objectCountReused = reusedObjects,
                            orphanObjectIds = orphanIds,
                            detail = "Source changed while snapshot was being captured: ${source.relativePath}"
                        )
                        CaptureStatus.CORRUPT -> return@use PortableDataSnapshotResult(
                            PortableDataSnapshotStatus.OBJECT_STORE_CORRUPT,
                            objectCountCreated = createdObjects,
                            objectCountReused = reusedObjects,
                            orphanObjectIds = orphanIds,
                            detail = "Existing content-addressed object failed verification: ${captured.hash}"
                        )
                        CaptureStatus.CREATED -> {
                            createdObjects++
                            orphanIds += captured.hash
                        }
                        CaptureStatus.REUSED -> reusedObjects++
                        CaptureStatus.FAILED -> return@use PortableDataSnapshotResult(
                            PortableDataSnapshotStatus.IO_FAILURE,
                            objectCountCreated = createdObjects,
                            objectCountReused = reusedObjects,
                            orphanObjectIds = orphanIds,
                            detail = "Unable to persist snapshot object for ${source.relativePath}."
                        )
                    }
                    expected[source.relativePath] = PortableDataExpectedFile(source.size, captured.hash)
                }

                // Content-addressed storage performs physical deduplication during capture.
                // This planner independently classifies path-level copy/reuse/removal actions.
                val incrementalPlan = PortableDataIncrementalBackupPlanner.plan(
                    currentExpected = expected,
                    previous = previous,
                    maxSnapshotBytes = maxTotalBytes
                )
                if (!incrementalPlan.canCreateSnapshot) {
                    val status = when (incrementalPlan.status) {
                        PortableDataIncrementalBackupStatus.DATA_BUDGET_EXCEEDED -> PortableDataSnapshotStatus.QUOTA_EXCEEDED
                        PortableDataIncrementalBackupStatus.INVALID_BASELINE -> PortableDataSnapshotStatus.SNAPSHOT_HISTORY_INVALID
                        else -> PortableDataSnapshotStatus.INVALID_DATA_TREE
                    }
                    return@use PortableDataSnapshotResult(
                        status,
                        objectCountCreated = createdObjects,
                        objectCountReused = reusedObjects,
                        orphanObjectIds = orphanIds,
                        detail = "Incremental backup plan rejected before manifest publication: " + incrementalPlan.reasons.joinToString()
                    )
                }

                val manifest = PortableDataVersionManifest(
                    snapshotId = snapshotId,
                    generation = generation,
                    createdAtEpochMillis = createdAtEpochMillis,
                    parentSnapshotId = parent,
                    files = expected
                )
                val encoded = PortableDataVersionManifestCodec.encode(manifest)
                    ?: return@use PortableDataSnapshotResult(
                        PortableDataSnapshotStatus.QUOTA_EXCEEDED,
                        objectCountCreated = createdObjects,
                        objectCountReused = reusedObjects,
                        orphanObjectIds = orphanIds,
                        detail = "Snapshot manifest exceeded its format limits."
                    )
                when (publishManifest(snapshotId, encoded)) {
                    PublishStatus.PUBLISHED -> PortableDataSnapshotResult(
                        PortableDataSnapshotStatus.CREATED, manifest,
                        createdObjects, reusedObjects, emptyList(),
                        "Snapshot manifest committed after all immutable objects were verified. Total bytes: " + total + "; new bytes: " + incrementalPlan.bytesToCopy + "; reusable bytes: " + incrementalPlan.bytesReusable + "; removed paths: " + incrementalPlan.removedFileCount + ".",
                        incrementalPlan = incrementalPlan
                    )
                    PublishStatus.ATOMIC_UNAVAILABLE -> PortableDataSnapshotResult(
                        PortableDataSnapshotStatus.ATOMIC_COMMIT_UNAVAILABLE,
                        objectCountCreated = createdObjects,
                        objectCountReused = reusedObjects,
                        orphanObjectIds = orphanIds,
                        detail = "Filesystem does not support required atomic manifest publication."
                    )
                    PublishStatus.FAILED -> PortableDataSnapshotResult(
                        PortableDataSnapshotStatus.IO_FAILURE,
                        objectCountCreated = createdObjects,
                        objectCountReused = reusedObjects,
                        orphanObjectIds = orphanIds,
                        detail = "Manifest publication failed; no completed snapshot is reported."
                    )
                }
            }
        } catch (failure: Exception) {
            failure(PortableDataSnapshotStatus.IO_FAILURE,
                "Snapshot operation failed safely: ${failure.javaClass.simpleName}.")
        }
    }

    /** Loads one manifest and verifies every referenced immutable object. */
    fun verifySnapshot(snapshotId: String): Boolean {
        if (!ID_PATTERN.matches(snapshotId)) return false
        return runCatching {
            rootLock.acquire().use {
                verifyStoreDirectories()
                val manifestPath = manifestsRoot.resolve("$snapshotId.manifest")
                if (!isSafeRegularFile(manifestPath, manifestsRoot)) return@use false
                val bytes = readBounded(manifestPath, MAX_MANIFEST_BYTES) ?: return@use false
                val manifest = PortableDataVersionManifestCodec.decode(bytes) ?: return@use false
                if (manifest.snapshotId != snapshotId) return@use false
                manifest.files.all { (path, expected) ->
                    val objectPath = objectsRoot.resolve("${expected.sha256}.blob")
                    isSafeRegularFile(objectPath, objectsRoot) &&
                        verifyFile(objectPath, expected.sizeBytes, expected.sha256)
                }
            }
        }.getOrDefault(false)
    }

    /** Lists only canonical manifests; malformed entries make the listing fail closed. */
    fun listSnapshots(): List<PortableDataVersionManifest>? = runCatching {
        rootLock.acquire().use {
            verifyStoreDirectories()
            readHistory()
        }
    }.getOrNull()

    private data class SourceFile(
        val path: Path,
        val relativePath: String,
        val size: Long,
        val before: BasicFileAttributes
    )

    private enum class CaptureStatus { CREATED, REUSED, CHANGED, CORRUPT, FAILED }
    private data class CaptureResult(val status: CaptureStatus, val hash: String)
    private enum class PublishStatus { PUBLISHED, ATOMIC_UNAVAILABLE, FAILED }

    // Private vault and internal metadata use separate backup/restore contracts.
    private val snapshotExcludedAreas = setOf("vault", "metadata")

    private fun scanSources(maxEntries: Int, maxBytes: Long): List<SourceFile>? {
        val result = mutableListOf<SourceFile>()
        var total = 0L
        var invalid = false
        Files.walkFileTree(dataRoot, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (Files.isSymbolicLink(dir)) {
                    invalid = true
                    return FileVisitResult.SKIP_SUBTREE
                }
                if (dir != dataRoot) {
                    val relativeDirectory = dataRoot.relativize(dir).joinToString("/") { it.toString() }
                    val segments = relativeDirectory.split("/")
                    val areaName = segments.firstOrNull()
                    if (areaName != null && areaName in snapshotExcludedAreas) return FileVisitResult.SKIP_SUBTREE
                    if (segments.size == 1) {
                        if (PortableDataArea.fromDirectory(areaName.orEmpty()) == null) invalid = true
                    } else {
                        val parsed = PortableDataPathPolicy.parse("$relativeDirectory/placeholder")
                        if (parsed == null) invalid = true
                    }
                }
                return if (invalid) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (Files.isSymbolicLink(file) || !attrs.isRegularFile) {
                    invalid = true
                    return FileVisitResult.TERMINATE
                }
                val relative = "data/" + dataRoot.relativize(file).joinToString("/") { it.toString() }
                val parsed = PortableDataPathPolicy.parse(relative.removePrefix("data/"))
                if (parsed == null || relative != parsed.normalizedPath ||
                    attrs.size() < 0L || attrs.size() > parsed.area.maxEntryBytes ||
                    result.size >= maxEntries || total > maxBytes - attrs.size()) {
                    invalid = true
                    return FileVisitResult.TERMINATE
                }
                total += attrs.size()
                result += SourceFile(file, relative, attrs.size(), attrs)
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: java.io.IOException): FileVisitResult {
                invalid = true
                return FileVisitResult.TERMINATE
            }
        })
        return if (invalid) null else result.sortedBy { it.relativePath }
    }

    private fun captureObject(source: SourceFile): CaptureResult {
        // Hash first without creating a temporary copy. Most recurring snapshots
        // contain unchanged blobs; this avoids rewriting them into disposable temp files.
        val sourceHash = hashStableSource(source)
            ?: return CaptureResult(CaptureStatus.CHANGED, "")
        val destination = objectsRoot.resolve(sourceHash + ".blob")
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
            if (!isSafeRegularFile(destination, objectsRoot) ||
                !verifyFile(destination, source.size, sourceHash)) {
                return CaptureResult(CaptureStatus.CORRUPT, sourceHash)
            }
            return CaptureResult(CaptureStatus.REUSED, sourceHash)
        }

        // New/changed content is copied only after its digest is known. Re-hash
        // during the copy and compare with the first pass to detect source races.
        val temporary = runCatching {
            Files.createTempFile(objectsRoot, ".object-", ".part")
        }.getOrNull() ?: return CaptureResult(CaptureStatus.FAILED, "")
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            Files.newInputStream(source.path).use { input ->
                FileChannel.open(temporary, StandardOpenOption.WRITE).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        if (copied > source.size - count) return CaptureResult(CaptureStatus.CHANGED, sourceHash)
                        digest.update(buffer, 0, count)
                        val bytes = ByteBuffer.wrap(buffer, 0, count)
                        while (bytes.hasRemaining()) output.write(bytes)
                        copied += count
                    }
                    output.force(true)
                }
            }
            val copiedHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (copied != source.size || copiedHash != sourceHash ||
                !sourceAttributesStillMatch(source)) {
                return CaptureResult(CaptureStatus.CHANGED, sourceHash)
            }
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE)
                CaptureResult(CaptureStatus.CREATED, sourceHash)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                CaptureResult(CaptureStatus.FAILED, sourceHash)
            } catch (_: java.nio.file.FileAlreadyExistsException) {
                if (isSafeRegularFile(destination, objectsRoot) &&
                    verifyFile(destination, source.size, sourceHash)) {
                    CaptureResult(CaptureStatus.REUSED, sourceHash)
                } else CaptureResult(CaptureStatus.CORRUPT, sourceHash)
            }
        } catch (_: Exception) {
            CaptureResult(CaptureStatus.FAILED, sourceHash)
        } finally {
            runCatching { Files.deleteIfExists(temporary) }
        }
    }

    /** Returns a digest only if the source remained the same regular file while hashing. */
    private fun hashStableSource(source: SourceFile): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        var readBytes = 0L
        Files.newInputStream(source.path).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                if (readBytes > source.size - count) return null
                digest.update(buffer, 0, count)
                readBytes += count
            }
        }
        if (readBytes != source.size || !sourceAttributesStillMatch(source)) return null
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun sourceAttributesStillMatch(source: SourceFile): Boolean {
        val after = runCatching {
            Files.readAttributes(source.path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        }.getOrNull() ?: return false
        return after.isRegularFile && !Files.isSymbolicLink(source.path) &&
            after.size() == source.size &&
            after.lastModifiedTime() == source.before.lastModifiedTime() &&
            (source.before.fileKey() == null || after.fileKey() == source.before.fileKey())
    }

    private fun publishManifest(id: String, bytes: ByteArray): PublishStatus {
        val target = manifestsRoot.resolve("$id.manifest")
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return PublishStatus.FAILED
        val temporary = runCatching {
            Files.createTempFile(manifestsRoot, ".manifest-", ".part")
        }.getOrNull() ?: return PublishStatus.FAILED
        return try {
            FileChannel.open(temporary, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE)
            runCatching { FileChannel.open(manifestsRoot, StandardOpenOption.READ).use { it.force(true) } }
            PublishStatus.PUBLISHED
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            PublishStatus.ATOMIC_UNAVAILABLE
        } catch (_: Exception) {
            PublishStatus.FAILED
        } finally {
            runCatching { Files.deleteIfExists(temporary) }
        }
    }

    private fun readHistory(): List<PortableDataVersionManifest>? {
        val result = mutableListOf<PortableDataVersionManifest>()
        Files.list(manifestsRoot).use { paths ->
            val all = paths.toList()
            if (all.size > MAX_HISTORY) return null
            for (path in all) {
                if (path.fileName.toString().startsWith(".")) continue
                if (!path.fileName.toString().matches(Regex("[a-f0-9]{32}\\.manifest")) ||
                    !isSafeRegularFile(path, manifestsRoot)) return null
                val bytes = readBounded(path, MAX_MANIFEST_BYTES) ?: return null
                val manifest = PortableDataVersionManifestCodec.decode(bytes) ?: return null
                if (path.fileName.toString() != "${manifest.snapshotId}.manifest") return null
                result += manifest
            }
        }
        val ordered = result.sortedBy { it.generation }
        if (ordered.map { it.generation }.distinct().size != ordered.size ||
            ordered.map { it.snapshotId }.distinct().size != ordered.size) return null
        for (index in ordered.indices) {
            val expectedParent = if (index == 0) null else ordered[index - 1].snapshotId
            if (ordered[index].parentSnapshotId != expectedParent) return null
        }
        return ordered
    }

    private fun verifyStoreDirectories() {
        requireSafeDirectory(root, stagingRoot)
        requireSafeDirectory(root, snapshotRoot)
        requireSafeDirectory(snapshotRoot, objectsRoot)
        requireSafeDirectory(snapshotRoot, manifestsRoot)
    }

    private fun ensureDirectory(parent: Path, directory: Path) {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            requireSafeDirectory(parent, directory)
        } else Files.createDirectory(directory)
    }

    private fun requireSafeDirectory(parent: Path, directory: Path) {
        require(!Files.isSymbolicLink(directory) &&
            Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) &&
            directory.toRealPath().startsWith(parent.toRealPath())) {
            "Unsafe snapshot storage directory."
        }
    }

    private fun isSafeRegularFile(path: Path, parent: Path): Boolean =
        !Files.isSymbolicLink(path) &&
            Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            path.toRealPath().startsWith(parent.toRealPath())

    private fun verifyFile(path: Path, size: Long, hash: String): Boolean {
        if (!isSafeRegularFile(path, objectsRoot)) return false
        val actualSize = runCatching { Files.size(path) }.getOrNull() ?: return false
        if (actualSize != size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        return runCatching {
            Files.newInputStream(path).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > 0) digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) } == hash
        }.getOrDefault(false)
    }

    private fun readBounded(path: Path, maxBytes: Int): ByteArray? {
        if (!isSafeRegularFile(path, manifestsRoot)) return null
        val size = runCatching { Files.size(path) }.getOrNull() ?: return null
        if (size !in 1..maxBytes.toLong()) return null
        return runCatching { Files.readAllBytes(path) }.getOrNull()
            ?.takeIf { it.size.toLong() == size }
    }

    private fun randomId(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun failure(status: PortableDataSnapshotStatus, detail: String) =
        PortableDataSnapshotResult(status, detail = detail)

    companion object {
        private const val MAX_HISTORY = 10_000
        private const val MAX_MANIFEST_BYTES = 1_048_576
        private val ID_PATTERN = Regex("[a-f0-9]{32}")
    }
}
