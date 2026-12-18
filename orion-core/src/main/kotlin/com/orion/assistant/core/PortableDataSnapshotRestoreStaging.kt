package com.orion.assistant.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID

data class PortableDataSnapshotStagedFile(
    val targetPath: String,
    val sizeBytes: Long,
    val sha256: String,
    val stagedPath: Path
)

/**
 * Owns a complete, verified set of restore payloads. Closing the batch removes
 * only its private staging session; it never changes live data/ or snapshots.
 */
class PortableDataSnapshotRestoreBatch internal constructor(
    val snapshotId: String,
    val generation: Long,
    /** Trust domain that authenticated the complete snapshot history before staging. */
    internal val verifiedTrustDomainId: String,
    stagedFiles: List<PortableDataSnapshotStagedFile>,
    private val sessionDirectory: Path
) : AutoCloseable {
    val stagedFiles: List<PortableDataSnapshotStagedFile> = stagedFiles.toList()
    private var closed = false

    /**
     * Confirms that a staged payload is the exact canonical path owned by this
     * batch, rather than an arbitrary regular file supplied by a forged batch.
     * This is defense in depth for internal callers; the publisher still
     * rechecks the payload fingerprint immediately before transaction staging.
     */
    internal fun ownsStagedFile(file: PortableDataSnapshotStagedFile): Boolean {
        if (!file.targetPath.startsWith("data/")) return false
        val parsed = PortableDataPathPolicy.parse(file.targetPath.removePrefix("data/"))
            ?: return false
        if (parsed.normalizedPath != file.targetPath) return false
        return runCatching {
            val session = sessionDirectory.toRealPath()
            val payloadRoot = session.resolve("payload").toRealPath()
            if (Files.isSymbolicLink(sessionDirectory) ||
                Files.isSymbolicLink(session.resolve("payload")) ||
                !payloadRoot.startsWith(session)) return@runCatching false
            val expected = payloadRoot.resolve(file.targetPath.removePrefix("data/")).normalize()
            val candidate = file.stagedPath.toAbsolutePath().normalize()
            if (candidate != expected.toAbsolutePath().normalize() ||
                !candidate.startsWith(payloadRoot)) return@runCatching false
            var current = payloadRoot
            for (part in payloadRoot.relativize(candidate)) {
                current = current.resolve(part)
                if (Files.isSymbolicLink(current)) return@runCatching false
            }
            Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS) &&
                candidate.toRealPath().startsWith(payloadRoot)
        }.getOrDefault(false)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        if (Files.exists(sessionDirectory, LinkOption.NOFOLLOW_LINKS)) {
            Files.walk(sessionDirectory).use { paths ->
                paths.sorted(java.util.Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }
}

/**
 * Materializes a previously planned snapshot restore into isolated staging.
 *
 * It re-reads and validates the canonical manifest and every referenced object
 * while holding the shared root lock. CREATE/REPLACE payloads are copied to a
 * private session, bounded by the manifest size, SHA-256 checked in flight and
 * checked again after persistence. KEEP_IDENTICAL operations need no payload.
 *
 * This class deliberately has no publish method. The companion
 * PortableDataSnapshotRestorePublisher consumes its batch, verifies that each
 * payload remains inside the batch-owned staging directory, re-checks every
 * live compare-and-swap precondition under the shared root lock, and commits
 * through PortableDataFileSystemStore's transaction journal.
 */
class PortableDataSnapshotRestoreStaging(
    rootDirectory: Path,
    private val trustVerifier: PortableDataSnapshotManifestTrustVerifier? = null
) {
    private val root: Path
    private val stagingRoot: Path
    private val restoreStagingRoot: Path
    private val snapshotRoot: Path
    private val objectsRoot: Path
    private val manifestsRoot: Path
    private val rootLock: PortableDataRootLock

    init {
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        // Restore batches have a distinct lifecycle from import transactions.
        // PortableDataFileSystemStore recovery owns only .orion-staging and must
        // never mistake an active, not-yet-published restore batch for an orphan.
        stagingRoot = root.resolve(".orion-staging")
        restoreStagingRoot = root.resolve(".orion-restore-staging")
        snapshotRoot = root.resolve(".orion-snapshots")
        objectsRoot = snapshotRoot.resolve("objects")
        manifestsRoot = snapshotRoot.resolve("manifests")
        requireSafeDirectory(root, stagingRoot)
        requireSafeDirectory(root, restoreStagingRoot)
        requireSafeDirectory(root, snapshotRoot)
        requireSafeDirectory(snapshotRoot, objectsRoot)
        requireSafeDirectory(snapshotRoot, manifestsRoot)
        rootLock = PortableDataRootLock(root, stagingRoot)
    }

    fun stage(plan: PortableDataSnapshotRestorePlan): PortableDataSnapshotRestoreBatch {
        require(plan.canExecute) { "Only a READY snapshot restore plan can be staged." }
        require(plan.snapshotId.matches(ID_PATTERN) && plan.generation > 0L) {
            "Snapshot restore plan identity is invalid."
        }
        require(plan.operations.map { it.targetPath }.distinct().size == plan.operations.size) {
            "Snapshot restore plan contains duplicate targets."
        }
        require(plan.operations.all { it.action != PortableDataSnapshotRestoreAction.CONFLICT }) {
            "Snapshot restore plan contains unresolved conflicts."
        }

        return rootLock.acquire().use {
            verifyDirectories()
            val manifestPath = manifestsRoot.resolve("${plan.snapshotId}.manifest")
            val manifestBytes = readBounded(manifestPath, MAX_MANIFEST_BYTES)
                ?: error("Snapshot manifest is missing, unsafe or oversized.")
            val manifest = PortableDataVersionManifestCodec.decode(manifestBytes)
                ?: error("Snapshot manifest is invalid.")
            require(manifest.snapshotId == plan.snapshotId && manifest.generation == plan.generation) {
                "Restore plan no longer matches the stored snapshot."
            }

            // Hashes prove object integrity, not provenance. Restoration is refused
            // unless independently trusted signing keys AND a protected history anchor
            // authenticate the complete canonical chain.
            val verifier = requireNotNull(trustVerifier) { "Snapshot restore requires an independent manifest trust verifier." }
            require(verifier.trustDomainId.matches(Regex("[a-f0-9]{64}"))) {
                "Snapshot restore trust domain is invalid."
            }
            require(verifyTrustedHistory(verifier, plan.snapshotId, manifestBytes)) {
                "Snapshot manifest signature or protected history anchor verification failed."
            }

            // Revalidate the complete snapshot, not only selected entries, before
            // exposing any staged payload to a future publisher.
            manifest.files.forEach { (path, expected) ->
                val objectPath = objectsRoot.resolve("${expected.sha256}.blob")
                require(verifyObject(objectPath, expected)) {
                    "Snapshot object failed verification for $path."
                }
            }

            plan.operations.forEach { operation ->
                require(operation.targetPath.startsWith("data/")) { "Restore target is outside data/." }
                val expectedPath = manifest.files[operation.targetPath]
                    ?: error("Restore target is absent from the stored snapshot.")
                require(operation.snapshotFile == expectedPath) {
                    "Restore plan metadata differs from the stored snapshot."
                }
                when (operation.action) {
                    PortableDataSnapshotRestoreAction.CREATE ->
                        require(operation.expectedLiveState == PortableDataSnapshotLiveState.ABSENT &&
                            operation.expectedLiveFile == null) { "CREATE has an invalid live precondition." }
                    PortableDataSnapshotRestoreAction.REPLACE ->
                        require(operation.expectedLiveState == PortableDataSnapshotLiveState.PRESENT &&
                            operation.expectedLiveFile != null &&
                            operation.expectedLiveFile.sizeBytes >= 0L &&
                            operation.expectedLiveFile.sha256.matches(Regex("[a-f0-9]{64}"))) {
                            "REPLACE has no valid exact live precondition."
                        }
                    PortableDataSnapshotRestoreAction.KEEP_IDENTICAL ->
                        require(operation.expectedLiveState == PortableDataSnapshotLiveState.PRESENT &&
                            operation.expectedLiveFile == expectedPath) { "KEEP_IDENTICAL precondition is invalid." }
                    PortableDataSnapshotRestoreAction.CONFLICT ->
                        error("Unresolved restore conflict.")
                }
            }

            val session = Files.createTempDirectory(restoreStagingRoot, "snapshot-restore-${UUID.randomUUID()}-")
            try {
                require(session.toRealPath().parent == restoreStagingRoot.toRealPath()) {
                    "Snapshot restore staging session escaped its root."
                }
                val payloadRoot = session.resolve("payload")
                Files.createDirectory(payloadRoot)
                val staged = mutableListOf<PortableDataSnapshotStagedFile>()

                plan.operations.filter {
                    it.action == PortableDataSnapshotRestoreAction.CREATE ||
                        it.action == PortableDataSnapshotRestoreAction.REPLACE
                }.sortedBy { it.targetPath }.forEach { operation ->
                    val expected = operation.snapshotFile
                    val objectPath = objectsRoot.resolve("${expected.sha256}.blob")
                    val relative = operation.targetPath.removePrefix("data/")
                    val destination = payloadRoot.resolve(relative).normalize()
                    require(destination.startsWith(payloadRoot)) { "Staged restore path escaped its session." }
                    createSafeParents(payloadRoot, destination.parent)
                    copyAndVerify(objectPath, destination, expected)
                    staged += PortableDataSnapshotStagedFile(
                        operation.targetPath, expected.sizeBytes, expected.sha256, destination
                    )
                }
                PortableDataSnapshotRestoreBatch(
                    manifest.snapshotId, manifest.generation, verifier.trustDomainId, staged, session
                )
            } catch (failure: Throwable) {
                runCatching { deleteTree(session) }
                throw failure
            }
        }
    }

    /** Verifies every signed manifest, parent link and protected history high-water mark. */
    private fun verifyTrustedHistory(
        verifier: PortableDataSnapshotManifestTrustVerifier,
        requestedSnapshotId: String,
        requestedManifestBytes: ByteArray
    ): Boolean = runCatching {
        val paths = Files.list(manifestsRoot).use { it.toList() }
        if (paths.isEmpty() || paths.size > MAX_HISTORY) return false
        val manifests = paths.map { path ->
            if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) ||
                !path.fileName.toString().endsWith(".manifest")) return false
            val bytes = readBounded(path, MAX_MANIFEST_BYTES) ?: return false
            val decoded = PortableDataVersionManifestCodec.decode(bytes) ?: return false
            Triple(path, bytes, decoded)
        }.sortedBy { it.third.generation }
        if (manifests.map { it.third.snapshotId }.distinct().size != manifests.size) return false
        var previous: PortableDataVersionManifest? = null
        for ((path, bytes, manifest) in manifests) {
            if (path.fileName.toString() != "${manifest.snapshotId}.manifest" ||
                !verifier.verify(manifest.snapshotId, bytes)) return false
            val prior = previous
            if (prior == null) {
                if (manifest.generation != 1L || manifest.parentSnapshotId != null) return false
            } else if (manifest.generation != prior.generation + 1L ||
                manifest.parentSnapshotId != prior.snapshotId) return false
            previous = manifest
        }
        val requested = manifests.singleOrNull { it.third.snapshotId == requestedSnapshotId } ?: return false
        if (!requested.second.contentEquals(requestedManifestBytes)) return false
        val highest = previous?.generation ?: return false
        verifier.verifyHistory(manifests.map { it.third.snapshotId }, highest)
    }.getOrDefault(false)

    private fun verifyDirectories() {
        requireSafeDirectory(root, stagingRoot)
        requireSafeDirectory(root, restoreStagingRoot)
        requireSafeDirectory(root, snapshotRoot)
        requireSafeDirectory(snapshotRoot, objectsRoot)
        requireSafeDirectory(snapshotRoot, manifestsRoot)
    }

    private fun verifyObject(path: Path, expected: PortableDataExpectedFile): Boolean {
        if (!isSafeRegularFile(path, objectsRoot)) return false
        val before = runCatching {
            Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        }.getOrNull() ?: return false
        if (before.size() != expected.sizeBytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        val count = try {
            Files.newInputStream(path).use { input -> digestBounded(input, digest, expected.sizeBytes) }
        } catch (_: Exception) { return false }
        val after = runCatching {
            Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        }.getOrNull() ?: return false
        return count == expected.sizeBytes &&
            digest.digest().toHex() == expected.sha256 &&
            after.size() == before.size() &&
            after.lastModifiedTime() == before.lastModifiedTime() &&
            (before.fileKey() == null || after.fileKey() == before.fileKey())
    }

    private fun copyAndVerify(
        source: Path,
        destination: Path,
        expected: PortableDataExpectedFile
    ) {
        val before = Files.readAttributes(source, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        require(before.isRegularFile && !Files.isSymbolicLink(source) &&
            before.size() == expected.sizeBytes) { "Snapshot object is not a safe regular file." }
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        Files.newInputStream(source).use { input ->
            FileChannel.open(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    require(copied <= expected.sizeBytes - read.toLong()) {
                        "Snapshot object exceeded its declared size."
                    }
                    digest.update(buffer, 0, read)
                    val bytes = ByteBuffer.wrap(buffer, 0, read)
                    while (bytes.hasRemaining()) output.write(bytes)
                    copied += read.toLong()
                }
                output.force(true)
            }
        }
        val after = Files.readAttributes(source, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        require(copied == expected.sizeBytes && digest.digest().toHex() == expected.sha256 &&
            after.size() == before.size() &&
            after.lastModifiedTime() == before.lastModifiedTime() &&
            (before.fileKey() == null || after.fileKey() == before.fileKey())) {
            "Snapshot object changed or failed SHA-256 verification during staging."
        }
        require(Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS) &&
            !Files.isSymbolicLink(destination) &&
            Files.size(destination) == expected.sizeBytes &&
            sha256File(destination, expected.sizeBytes) == expected.sha256) {
            "Persisted restore payload failed read-back verification."
        }
    }

    private fun digestBounded(input: InputStream, digest: MessageDigest, expectedSize: Long): Long {
        var total = 0L
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            require(total <= expectedSize - read.toLong()) { "Snapshot object grew beyond its declared size." }
            digest.update(buffer, 0, read)
            total += read.toLong()
        }
        return total
    }

    private fun sha256File(path: Path, expectedSize: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val count = Files.newInputStream(path).use { digestBounded(it, digest, expectedSize) }
        require(count == expectedSize) { "Staged file size changed during read-back." }
        return digest.digest().toHex()
    }

    private fun readBounded(path: Path, maximum: Int): ByteArray? {
        if (!isSafeRegularFile(path, manifestsRoot)) return null
        val size = runCatching { Files.size(path) }.getOrNull() ?: return null
        if (size !in 1..maximum.toLong()) return null
        return runCatching { Files.readAllBytes(path) }.getOrNull()
            ?.takeIf { it.size.toLong() == size }
    }

    private fun isSafeRegularFile(path: Path, parent: Path): Boolean =
        !Files.isSymbolicLink(path) &&
            Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            path.toRealPath().startsWith(parent.toRealPath())

    private fun requireSafeDirectory(parent: Path, directory: Path) {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            require(!Files.isSymbolicLink(directory) &&
                Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) &&
                directory.toRealPath().startsWith(parent.toRealPath())) {
                "Unsafe snapshot restore directory."
            }
        } else {
            Files.createDirectories(directory)
            require(!Files.isSymbolicLink(directory) && directory.toRealPath().startsWith(parent.toRealPath()))
        }
    }

    private fun createSafeParents(base: Path, parent: Path) {
        require(parent.normalize().startsWith(base.normalize()))
        var current = base
        for (part in base.relativize(parent)) {
            current = current.resolve(part)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                require(!Files.isSymbolicLink(current) &&
                    Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    "Unsafe restore staging directory."
                }
            } else Files.createDirectory(current)
        }
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(path).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private companion object {
        const val BUFFER_SIZE = 32 * 1024
        const val MAX_MANIFEST_BYTES = 1_048_576
        const val MAX_HISTORY = 10_000
        val ID_PATTERN = Regex("[a-f0-9]{32}")
    }
}
