package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/**
 * Durable, canonical pin registry for immutable snapshots.
 *
 * Pinning is performed only for a snapshot whose manifest and every referenced
 * object currently verify. Reads and writes share PortableDataRootLock with
 * snapshot capture and data publication. Updates use a same-directory temp file
 * and require ATOMIC_MOVE; unsupported filesystems fail closed.
 */
class PortableDataSnapshotPinStore(rootDirectory: Path) {
    private val root: Path
    private val stagingRoot: Path
    private val snapshotRoot: Path
    private val objectsRoot: Path
    private val manifestsRoot: Path
    private val pinsFile: Path
    private val rootLock: PortableDataRootLock

    init {
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        stagingRoot = root.resolve(".orion-staging")
        snapshotRoot = root.resolve(".orion-snapshots")
        ensureDirectory(root, stagingRoot)
        ensureDirectory(root, snapshotRoot)
        objectsRoot = snapshotRoot.resolve("objects")
        manifestsRoot = snapshotRoot.resolve("manifests")
        ensureDirectory(snapshotRoot, objectsRoot)
        ensureDirectory(snapshotRoot, manifestsRoot)
        pinsFile = snapshotRoot.resolve("pins.orion")
        rootLock = PortableDataRootLock(root, stagingRoot)
    }

    /** Returns true only when a new durable pin was added. */
    fun pin(snapshotId: String): Boolean {
        require(ID_PATTERN.matches(snapshotId)) { "Invalid snapshot identifier." }
        return rootLock.acquire().use {
            verifyDirectories()
            val current = readPins()
            require(verifySnapshot(snapshotId)) {
                "Cannot pin a snapshot whose manifest or objects are missing or corrupt."
            }
            if (snapshotId in current) return@use false
            require(current.size < MAX_PINS) { "Snapshot pin registry reached its capacity." }
            writePins((current + snapshotId).sorted())
            true
        }
    }

    /** Returns true only when an existing pin was removed. */
    fun unpin(snapshotId: String): Boolean {
        require(ID_PATTERN.matches(snapshotId)) { "Invalid snapshot identifier." }
        return rootLock.acquire().use {
            verifyDirectories()
            val current = readPins()
            if (snapshotId !in current) return@use false
            writePins(current.filterNot { it == snapshotId })
            true
        }
    }

    /** Returns a deterministic immutable snapshot of the durable pin set. */
    fun listPinned(): List<String> = rootLock.acquire().use {
        verifyDirectories()
        readPins().toList()
    }

    /**
     * Builds a retention proposal from one lock-consistent view of manifests
     * and durable pins. It never deletes snapshots or objects.
     */
    fun planRetention(
        maxSnapshots: Int = 20,
        maxRetainedBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES,
        keepLatest: Int = 5
    ): PortableDataVersionRetentionPlan = rootLock.acquire().use {
        verifyDirectories()
        val pins = readPins().toSet()
        val history = readSnapshotHistory()
        val ids = history.map { it.snapshotId }.toSet()
        require(ids.containsAll(pins)) {
            "Pin registry references a snapshot that is missing from history."
        }
        val records = history.map { manifest ->
            PortableDataVersionRecord(
                snapshotId = manifest.snapshotId,
                generation = manifest.generation,
                createdAtEpochMillis = manifest.createdAtEpochMillis,
                totalBytes = manifest.totalBytes,
                pinned = manifest.snapshotId in pins
            )
        }
        PortableDataVersionRetentionPlanner.plan(
            records, maxSnapshots, maxRetainedBytes, keepLatest
        )
    }

    private fun readSnapshotHistory(): List<PortableDataVersionManifest> {
        val paths = Files.list(manifestsRoot).use { it.toList() }
        require(paths.size <= MAX_HISTORY) { "Snapshot history exceeds its scan limit." }
        val manifests = paths.map { path ->
            val name = path.fileName.toString()
            require(name.matches(Regex("[a-f0-9]{32}\\.manifest")) &&
                isSafeRegularFile(path, manifestsRoot)) {
                "Snapshot history contains an unsafe or temporary manifest entry."
            }
            val bytes = readBounded(path, MAX_MANIFEST_BYTES)
                ?: error("Snapshot manifest is missing, unsafe or oversized.")
            val manifest = PortableDataVersionManifestCodec.decode(bytes)
                ?: error("Snapshot manifest is malformed.")
            require(name == "${manifest.snapshotId}.manifest") {
                "Snapshot manifest filename does not match its identifier."
            }
            manifest
        }.sortedBy { it.generation }
        require(manifests.map { it.snapshotId }.distinct().size == manifests.size &&
            manifests.map { it.generation }.distinct().size == manifests.size) {
            "Snapshot history contains duplicate identifiers or generations."
        }
        manifests.forEachIndexed { index, manifest ->
            val expectedParent = if (index == 0) null else manifests[index - 1].snapshotId
            require(manifest.parentSnapshotId == expectedParent) {
                "Snapshot parent chain is inconsistent."
            }
        }
        return manifests
    }

    private fun verifySnapshot(snapshotId: String): Boolean {
        val manifestPath = manifestsRoot.resolve("$snapshotId.manifest")
        if (!isSafeRegularFile(manifestPath, manifestsRoot)) return false
        val bytes = readBounded(manifestPath, MAX_MANIFEST_BYTES) ?: return false
        val manifest = PortableDataVersionManifestCodec.decode(bytes) ?: return false
        if (manifest.snapshotId != snapshotId) return false
        return manifest.files.all { (_, expected) ->
            val objectPath = objectsRoot.resolve("${expected.sha256}.blob")
            verifyObject(objectPath, expected)
        }
    }

    private fun verifyObject(path: Path, expected: PortableDataExpectedFile): Boolean {
        if (!isSafeRegularFile(path, objectsRoot)) return false
        val size = runCatching { Files.size(path) }.getOrNull() ?: return false
        if (size != expected.sizeBytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        return try {
            Files.newInputStream(path).use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    require(count <= expected.sizeBytes - read.toLong()) {
                        "Snapshot object exceeds its manifest size."
                    }
                    digest.update(buffer, 0, read)
                    count += read.toLong()
                }
            }
            count == expected.sizeBytes && digest.digest().toHex() == expected.sha256
        } catch (_: Exception) { false }
    }

    private fun readPins(): List<String> {
        if (!Files.exists(pinsFile, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        require(isSafeRegularFile(pinsFile, snapshotRoot)) { "Snapshot pin registry is unsafe." }
        val size = Files.size(pinsFile)
        require(size in 1..MAX_PIN_FILE_BYTES.toLong()) { "Snapshot pin registry size is invalid." }
        val bytes = Files.readAllBytes(pinsFile)
        require(bytes.size.toLong() == size) { "Snapshot pin registry changed while reading." }
        return decodePins(bytes) ?: error("Snapshot pin registry is malformed; refusing mutation.")
    }

    private fun writePins(ids: List<String>) {
        val bytes = encodePins(ids) ?: error("Snapshot pin registry exceeds canonical limits.")
        val temporary = Files.createTempFile(snapshotRoot, ".pins-", ".tmp")
        try {
            FileChannel.open(temporary, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try {
                Files.move(
                    temporary, pinsFile,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (failure: AtomicMoveNotSupportedException) {
                throw IllegalStateException("Atomic snapshot pin update is unavailable.", failure)
            }
            runCatching { FileChannel.open(snapshotRoot, StandardOpenOption.READ).use { it.force(true) } }
        } finally {
            runCatching { Files.deleteIfExists(temporary) }
        }
    }

    private fun encodePins(ids: List<String>): ByteArray? {
        if (ids.size > MAX_PINS || ids.any { !ID_PATTERN.matches(it) } ||
            ids != ids.distinct().sorted()) return null
        val text = buildString {
            append(HEADER).append('\n')
            append(VERSION).append('\n')
            append(ids.size).append('\n')
            ids.forEach { append(it).append('\n') }
        }
        return text.toByteArray(StandardCharsets.UTF_8).takeIf { it.size <= MAX_PIN_FILE_BYTES }
    }

    private fun decodePins(bytes: ByteArray): List<String>? {
        if (bytes.isEmpty() || bytes.size > MAX_PIN_FILE_BYTES) return null
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) { return null }
        if (!text.endsWith("\n")) return null
        val lines = text.split('\n')
        if (lines.size < 4 || lines[0] != HEADER || lines[1] != VERSION || lines.last().isNotEmpty())
            return null
        val count = lines[2].toIntOrNull()?.takeIf {
            it in 0..MAX_PINS && it.toString() == lines[2]
        } ?: return null
        if (lines.size != count + 4) return null
        val ids = lines.subList(3, 3 + count)
        if (ids.any { !ID_PATTERN.matches(it) } || ids != ids.distinct().sorted()) return null
        return ids
    }

    private fun readBounded(path: Path, maximum: Int): ByteArray? {
        if (!isSafeRegularFile(path, manifestsRoot)) return null
        val size = runCatching { Files.size(path) }.getOrNull() ?: return null
        if (size !in 1..maximum.toLong()) return null
        return runCatching { Files.readAllBytes(path) }.getOrNull()
            ?.takeIf { it.size.toLong() == size }
    }

    private fun verifyDirectories() {
        requireSafeDirectory(root, stagingRoot)
        requireSafeDirectory(root, snapshotRoot)
        requireSafeDirectory(snapshotRoot, objectsRoot)
        requireSafeDirectory(snapshotRoot, manifestsRoot)
    }

    private fun ensureDirectory(parent: Path, directory: Path) {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            requireSafeDirectory(parent, directory)
        } else {
            Files.createDirectory(directory)
        }
    }

    private fun requireSafeDirectory(parent: Path, directory: Path) {
        require(!Files.isSymbolicLink(directory) &&
            Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) &&
            directory.toRealPath().startsWith(parent.toRealPath())) {
            "Unsafe snapshot pin storage directory."
        }
    }

    private fun isSafeRegularFile(path: Path, parent: Path): Boolean =
        !Files.isSymbolicLink(path) &&
            Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            path.toRealPath().startsWith(parent.toRealPath())

    private companion object {
        const val HEADER = "ORION-SNAPSHOT-PINS"
        const val VERSION = "1"
        const val MAX_PINS = 10_000
        const val MAX_HISTORY = 10_000
        const val MAX_PIN_FILE_BYTES = 256 * 1024
        const val MAX_MANIFEST_BYTES = 1_048_576
        const val BUFFER_SIZE = 32 * 1024
        val ID_PATTERN = Regex("[a-f0-9]{32}")
    }
}
