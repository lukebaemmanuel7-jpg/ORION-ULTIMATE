package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.FileAlreadyExistsException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID

enum class PortableDataSnapshotGcStatus {
    READY,
    INVALID_STORE,
    INVALID_HISTORY,
    TRUST_REQUIRED,
    INTEGRITY_FAILURE,
    SCAN_INCOMPLETE,
    STALE_PREVIEW,
    INVALID_CONFIRMATION,
    NOTHING_TO_CLEAN,
    CLEANED,
    CLEANUP_PENDING,
    RECOVERY_COMPLETED,
    RECOVERY_BLOCKED,
    IO_FAILURE
}

/** A verifier must use a public key already trusted independently by the device/user. */
interface PortableDataSnapshotHistoryTrustAnchor {
    /** Stable SHA-256 identity of a trust anchor stored independently of the snapshot directory. */
    val anchorId: String
    /** Must reject a history rolled back to an older valid signed prefix. */
    fun verifySnapshotHistory(snapshotIdsInGenerationOrder: List<String>, highestGeneration: Long): Boolean
}

/** A protected local anchor that can only advance after a caller verifies the full signed chain. */
interface PortableDataSnapshotHistoryRecorder : PortableDataSnapshotHistoryTrustAnchor {
    fun recordSnapshotHistory(snapshotIdsInGenerationOrder: List<String>, highestGeneration: Long): Boolean
}

interface PortableDataSnapshotManifestTrustVerifier {
    val trustDomainId: String
    /** Called while the GC service holds the shared root lock; implementation must be read-only and non-locking. */
    fun verify(snapshotId: String, canonicalManifestBytes: ByteArray): Boolean
    /** Verifies completeness/high-water generation using independently protected state. */
    fun verifyHistory(snapshotIdsInGenerationOrder: List<String>, highestGeneration: Long): Boolean
}

data class PortableDataSnapshotGcPreview(
    val status: PortableDataSnapshotGcStatus,
    val eligibleObjectIds: List<String>,
    val eligibleBytes: Long,
    val objectCount: Int,
    val referencedObjectCount: Int,
    val snapshotRetention: PortableDataVersionRetentionPlan?,
    val confirmationToken: String?,
    val detail: String
)

data class PortableDataSnapshotGcResult(
    val status: PortableDataSnapshotGcStatus,
    val deletedObjectIds: List<String> = emptyList(),
    val deletedBytes: Long = 0L,
    val detail: String
)

data class PortableDataSnapshotGcAuditRecord(
    val transactionId: String,
    val outcome: String,
    val objectIds: List<String>,
    val totalBytes: Long
)

/**
 * Explicitly authorized snapshot-object garbage collection for the JVM filesystem
 * adapter. Snapshot manifests are never deleted: their parent chain is immutable
 * and the current format has no authenticated history-compaction operation.
 *
 * Eligible objects are first moved atomically into a private quarantine with a
 * durable journal. Only after every move and hash check succeeds is a commit
 * marker written; deletion then becomes idempotent cleanup. An interrupted
 * pre-commit transaction is rolled back by recoverPendingTransactions().
 *
 * This is not an Android SAF adapter. The ORION root must be private and all
 * writers must cooperate with PortableDataRootLock.
 */
class PortableDataSnapshotGcService(
    rootDirectory: Path,
    private val manifestTrustVerifier: PortableDataSnapshotManifestTrustVerifier? = null
) {
    private val root: Path
    private val snapshotRoot: Path
    private val objectsRoot: Path
    private val manifestsRoot: Path
    private val stagingRoot: Path
    private val quarantineRoot: Path
    private val lock: PortableDataRootLock

    init {
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        snapshotRoot = root.resolve(".orion-snapshots")
        objectsRoot = snapshotRoot.resolve("objects")
        manifestsRoot = snapshotRoot.resolve("manifests")
        stagingRoot = root.resolve(".orion-staging")
        quarantineRoot = snapshotRoot.resolve(".gc-quarantine")
        lock = PortableDataRootLock(root, stagingRoot)
    }

    /** Reads the durable, append-only-per-transaction GC audit ledger. */
    fun listAuditRecords(): List<PortableDataSnapshotGcAuditRecord> = lock.acquire().use {
        verifyStore()
        val auditRoot = snapshotRoot.resolve(".gc-audit")
        if (!Files.exists(auditRoot, LinkOption.NOFOLLOW_LINKS)) return@use emptyList()
        require(safeDirectory(auditRoot, snapshotRoot)) { "GC audit directory is unsafe." }
        val paths = Files.list(auditRoot).use { it.toList() }
        require(paths.size <= MAX_AUDIT_RECORDS) { "GC audit record limit reached." }
        paths.map { path ->
            val name = path.fileName.toString()
            require(name.matches(Regex("[a-f0-9]{32}\\.audit")) && safeFile(path, auditRoot)) {
                "GC audit contains an unsafe or non-canonical entry."
            }
            val bytes = readBounded(path, MAX_AUDIT_BYTES)
                ?: error("GC audit record is unreadable or oversized.")
            val record = decodeAudit(bytes)
                ?: error("GC audit record is malformed.")
            require(name == "${record.transactionId}.audit") { "GC audit filename mismatch." }
            record
        }.sortedBy { it.transactionId }
    }

    /** Read-only proposal. The token binds the exact manifest set and orphan metadata. */
    fun preview(
        nowEpochMillis: Long,
        minimumAgeMillis: Long = DEFAULT_MINIMUM_AGE_MILLIS,
        maxEligibleBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES,
        maxHashBytes: Long = DEFAULT_MAX_HASH_BYTES,
        maxSnapshots: Int = 20,
        maxRetainedSnapshotBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES,
        keepLatest: Int = 5
    ): PortableDataSnapshotGcPreview {
        val scanned = try {
            lock.acquire().use {
                verifyStore()
                if (hasPendingTransactions()) {
                    return@use ScanResult.failure(
                        PortableDataSnapshotGcStatus.RECOVERY_BLOCKED,
                        "A previous GC transaction needs recovery before a new preview."
                    )
                }
                scan(maxHashBytes)
            }
        } catch (_: Exception) {
            return previewFailure(PortableDataSnapshotGcStatus.INVALID_STORE,
                "Snapshot storage is unsafe or cannot be inspected.")
        }
        if (scanned.status != PortableDataSnapshotGcStatus.READY) {
            return previewFailure(scanned.status, scanned.detail)
        }
        val objectPlan = PortableDataSnapshotObjectGcPlanner.plan(
            scanned.candidates, nowEpochMillis, minimumAgeMillis, maxEligibleBytes
        ) ?: return previewFailure(PortableDataSnapshotGcStatus.SCAN_INCOMPLETE,
            "Object candidate metadata failed validation.")
        val retention = runCatching {
            PortableDataSnapshotPinStore(root).planRetention(
                maxSnapshots, maxRetainedSnapshotBytes, keepLatest
            )
        }.getOrNull()
        val eligible = objectPlan.eligibleObjectIds.toList()
        val trusted = scanned.manifestsTrusted
        val token = if (trusted) fingerprint(
            scanned.manifestFingerprints, scanned.candidates, nowEpochMillis,
            minimumAgeMillis, maxEligibleBytes, maxHashBytes,
            manifestTrustVerifier?.trustDomainId ?: "EMPTY_HISTORY"
        ) else null
        return PortableDataSnapshotGcPreview(
            when {
                eligible.isEmpty() -> PortableDataSnapshotGcStatus.NOTHING_TO_CLEAN
                !trusted -> PortableDataSnapshotGcStatus.TRUST_REQUIRED
                else -> PortableDataSnapshotGcStatus.READY
            },
            eligible,
            objectPlan.eligibleBytes,
            scanned.candidates.size,
            scanned.references.size,
            retention,
            token,
            when {
                eligible.isEmpty() -> "No orphan object currently satisfies the age and byte-budget policy. Snapshot manifests were not modified."
                !trusted -> "Read-only candidate inventory only. Destructive cleanup is disabled because snapshot manifests are unsigned or no independently pinned trust verifier was supplied."
                else -> "Preview only. Explicit confirmation is required. Snapshot manifests are retained; only signature-verified, content-verified orphan objects can be collected."
            }
        )
    }

    /** Executes only the exact preview after an explicit token confirmation. */
    fun execute(
        preview: PortableDataSnapshotGcPreview,
        confirmationToken: String,
        nowEpochMillis: Long,
        minimumAgeMillis: Long = DEFAULT_MINIMUM_AGE_MILLIS,
        maxEligibleBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES,
        maxHashBytes: Long = DEFAULT_MAX_HASH_BYTES
    ): PortableDataSnapshotGcResult {
        if (preview.status != PortableDataSnapshotGcStatus.READY ||
            preview.confirmationToken.isNullOrBlank()) {
            return result(PortableDataSnapshotGcStatus.INVALID_CONFIRMATION,
                "Only a READY preview can be authorized.")
        }
        if (!constantTimeEquals(preview.confirmationToken, confirmationToken)) {
            return result(PortableDataSnapshotGcStatus.INVALID_CONFIRMATION,
                "Confirmation token does not match this preview.")
        }
        return try {
            lock.acquire().use {
                verifyStore()
                val recovery = recoverLocked()
                if (recovery == PortableDataSnapshotGcStatus.RECOVERY_BLOCKED) {
                    return@use result(recovery, "A previous GC transaction could not be recovered; no new cleanup was started.")
                }
                val current = scan(maxHashBytes)
                if (current.status != PortableDataSnapshotGcStatus.READY) {
                    return@use result(current.status, current.detail)
                }
                val currentToken = fingerprint(
                    current.manifestFingerprints, current.candidates, nowEpochMillis,
                    minimumAgeMillis, maxEligibleBytes, maxHashBytes,
                    manifestTrustVerifier?.trustDomainId ?: "EMPTY_HISTORY"
                )
                if (!constantTimeEquals(preview.confirmationToken, currentToken)) {
                    return@use result(PortableDataSnapshotGcStatus.STALE_PREVIEW,
                        "Snapshot history or object metadata changed after preview. Generate a new preview.")
                }
                val plan = PortableDataSnapshotObjectGcPlanner.plan(
                    current.candidates, nowEpochMillis, minimumAgeMillis, maxEligibleBytes
                ) ?: return@use result(PortableDataSnapshotGcStatus.SCAN_INCOMPLETE,
                    "Current object candidate set is invalid.")
                if (plan.eligibleObjectIds != preview.eligibleObjectIds ||
                    plan.eligibleBytes != preview.eligibleBytes) {
                    return@use result(PortableDataSnapshotGcStatus.STALE_PREVIEW,
                        "The eligible object set changed. Generate a new preview.")
                }
                if (plan.eligibleObjectIds.isEmpty()) {
                    return@use result(PortableDataSnapshotGcStatus.NOTHING_TO_CLEAN,
                        "There are no eligible orphan objects.")
                }
                collectLocked(plan.decisions.filter { it.eligible }.map {
                    GcEntry(it.sha256, it.sizeBytes, it.sha256)
                })
            }
        } catch (_: Exception) {
            result(PortableDataSnapshotGcStatus.IO_FAILURE,
                "Cleanup failed closed. Quarantine artifacts were preserved for recovery.")
        }
    }

    /** Explicit recovery entry point; never guesses when journal state is ambiguous. */
    fun recoverPendingTransactions(): PortableDataSnapshotGcResult = try {
        lock.acquire().use {
            verifyStore()
            val status = recoverLocked()
            if (status == PortableDataSnapshotGcStatus.RECOVERY_BLOCKED)
                result(status, "Recovery is blocked by an unsafe or inconsistent quarantine transaction.")
            else result(PortableDataSnapshotGcStatus.RECOVERY_COMPLETED,
                "Pending GC transactions were recovered or finalized.")
        }
    } catch (_: Exception) {
        result(PortableDataSnapshotGcStatus.RECOVERY_BLOCKED,
            "Recovery failed closed; quarantine data was preserved.")
    }

    private fun collectLocked(entries: List<GcEntry>): PortableDataSnapshotGcResult {
        val transactionId = UUID.randomUUID().toString().replace("-", "")
        Files.createDirectories(quarantineRoot)
        require(safeDirectory(quarantineRoot, snapshotRoot))
        val transaction = quarantineRoot.resolve(transactionId)
        Files.createDirectory(transaction)
        val payload = transaction.resolve("objects")
        Files.createDirectory(payload)
        val journal = encodeJournal(transactionId, entries)
        writeDurableNew(transaction.resolve("journal.orion"), journal)
        var committed = false
        try {
            for (entry in entries) {
                val source = objectsRoot.resolve("${entry.sha256}.blob")
                require(verifyObject(source, entry.sizeBytes, entry.sha256)) {
                    "Object changed after the cleanup plan was built."
                }
                val target = payload.resolve("${entry.sha256}.blob")
                atomicMove(source, target)
                require(verifyObject(target, entry.sizeBytes, entry.sha256)) {
                    "Quarantined object failed post-move verification."
                }
            }
            writeDurableNew(transaction.resolve("COMMITTED"), "ORION-GC-COMMITTED\n".toByteArray(StandardCharsets.UTF_8))
            committed = true
            if (!finalizeCommitted(transaction, entries)) {
                return result(PortableDataSnapshotGcStatus.CLEANUP_PENDING,
                    "GC was committed, but verified quarantine cleanup remains pending.")
            }
            return PortableDataSnapshotGcResult(
                PortableDataSnapshotGcStatus.CLEANED,
                entries.map { it.sha256 },
                entries.fold(0L) { total, entry -> Math.addExact(total, entry.sizeBytes) },
                "Verified orphan objects were quarantined, committed and removed. Snapshot manifests and data/ were untouched."
            )
        } catch (failure: Exception) {
            if (!committed) {
                val restored = rollback(transaction, entries)
                if (!restored) return result(PortableDataSnapshotGcStatus.RECOVERY_BLOCKED,
                    "GC failed and rollback could not be completed; all remaining quarantine artifacts were preserved.")
                return result(PortableDataSnapshotGcStatus.IO_FAILURE,
                    "GC failed before commit; moved objects were restored.")
            }
            return result(PortableDataSnapshotGcStatus.CLEANUP_PENDING,
                "GC was committed, but quarantine cleanup is pending and will be finalized by recovery.")
        }
    }

    private fun recoverLocked(): PortableDataSnapshotGcStatus {
        if (!Files.exists(quarantineRoot, LinkOption.NOFOLLOW_LINKS))
            return PortableDataSnapshotGcStatus.RECOVERY_COMPLETED
        if (!safeDirectory(quarantineRoot, snapshotRoot)) return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
        val transactions = runCatching { Files.list(quarantineRoot).use { it.toList() } }.getOrNull()
            ?: return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
        if (transactions.size > MAX_TRANSACTIONS) return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
        for (transaction in transactions) {
            if (!safeDirectory(transaction, quarantineRoot) ||
                !transaction.fileName.toString().matches(Regex("[a-f0-9]{32}"))) {
                return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
            }
            val journalPath = transaction.resolve("journal.orion")
            val marker = transaction.resolve("COMMITTED")
            if (!Files.exists(journalPath, LinkOption.NOFOLLOW_LINKS)) {
                // Journal creation precedes every object move. A journal-less
                // transaction is removable only when its payload directory is empty.
                if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
                val payload = transaction.resolve("objects")
                if (Files.exists(payload, LinkOption.NOFOLLOW_LINKS)) {
                    if (!safeDirectory(payload, transaction)) return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
                    val empty = runCatching { Files.list(payload).use { !it.findAny().isPresent } }.getOrDefault(false)
                    if (!empty) return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
                    Files.delete(payload)
                }
                val transactionEmpty = runCatching {
                    Files.list(transaction).use { !it.findAny().isPresent }
                }.getOrDefault(false)
                if (!transactionEmpty) return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
                Files.delete(transaction)
                continue
            }
            val parsed = readJournal(transaction) ?: return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
            if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
                if (!safeFile(marker, transaction) ||
                    !Files.readAllBytes(marker).contentEquals("ORION-GC-COMMITTED\n".toByteArray(StandardCharsets.UTF_8)))
                    return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
                if (!finalizeCommitted(transaction, parsed.second)) return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
            } else if (!rollback(transaction, parsed.second)) {
                return PortableDataSnapshotGcStatus.RECOVERY_BLOCKED
            }
        }
        return PortableDataSnapshotGcStatus.RECOVERY_COMPLETED
    }

    private fun rollback(transaction: Path, entries: List<GcEntry>): Boolean = runCatching {
        val payload = transaction.resolve("objects")
        require(safeDirectory(payload, transaction))
        for (entry in entries.asReversed()) {
            val quarantined = payload.resolve("${entry.sha256}.blob")
            val original = objectsRoot.resolve("${entry.sha256}.blob")
            val quarantineExists = Files.exists(quarantined, LinkOption.NOFOLLOW_LINKS)
            val originalExists = Files.exists(original, LinkOption.NOFOLLOW_LINKS)
            when {
                quarantineExists && !originalExists -> {
                    require(verifyObject(quarantined, entry.sizeBytes, entry.sha256))
                    atomicMove(quarantined, original)
                }
                quarantineExists && originalExists -> {
                    require(verifyObject(quarantined, entry.sizeBytes, entry.sha256))
                    require(verifyObject(original, entry.sizeBytes, entry.sha256))
                    Files.delete(quarantined)
                }
                !quarantineExists && originalExists ->
                    require(verifyObject(original, entry.sizeBytes, entry.sha256))
                else -> error("Both original and quarantined object are missing.")
            }
        }
        require(writeAudit(transaction.fileName.toString(), "ROLLED_BACK", entries))
        deleteEmptyTransaction(transaction)
        true
    }.getOrDefault(false)

    private fun finalizeCommitted(transaction: Path, entries: List<GcEntry>): Boolean = runCatching {
        val payload = transaction.resolve("objects")
        require(safeDirectory(payload, transaction))
        for (entry in entries) {
            val file = payload.resolve("${entry.sha256}.blob")
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                require(verifyObject(file, entry.sizeBytes, entry.sha256))
            }
            require(!Files.exists(objectsRoot.resolve("${entry.sha256}.blob"), LinkOption.NOFOLLOW_LINKS)) {
                "A committed orphan unexpectedly reappeared in the object store."
            }
        }
        require(writeAudit(transaction.fileName.toString(), "COMMITTED", entries))
        for (entry in entries) {
            Files.deleteIfExists(payload.resolve("${entry.sha256}.blob"))
        }
        deleteEmptyTransaction(transaction)
        true
    }.getOrDefault(false)

    private fun writeAudit(id: String, outcome: String, entries: List<GcEntry>): Boolean = runCatching {
        require(id.matches(Regex("[a-f0-9]{32}")))
        require(outcome == "COMMITTED" || outcome == "ROLLED_BACK")
        val auditRoot = snapshotRoot.resolve(".gc-audit")
        if (!Files.exists(auditRoot, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(auditRoot)
        require(safeDirectory(auditRoot, snapshotRoot))
        val auditPaths = Files.list(auditRoot).use { it.toList() }
        auditPaths.filter { it.fileName.toString().startsWith(".gc-audit-") }.forEach { temporary ->
            require(safeFile(temporary, auditRoot))
            Files.delete(temporary)
        }
        val target = auditRoot.resolve("$id.audit")
        val bytes = encodeAudit(id, outcome, entries)
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            require(safeFile(target, auditRoot) && Files.readAllBytes(target).contentEquals(bytes))
            return@runCatching true
        }
        val auditCount = auditPaths.count { it.fileName.toString().matches(Regex("[a-f0-9]{32}\\.audit")) }
        require(auditCount < MAX_AUDIT_RECORDS) { "GC audit record capacity reached." }
        val temporary = Files.createTempFile(auditRoot, ".gc-audit-", ".tmp")
        try {
            FileChannel.open(temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE)
            } catch (failure: AtomicMoveNotSupportedException) {
                throw IllegalStateException("Atomic GC audit publication is unavailable.", failure)
            } catch (failure: FileAlreadyExistsException) {
                require(safeFile(target, auditRoot) && Files.readAllBytes(target).contentEquals(bytes))
            }
            runCatching { FileChannel.open(auditRoot, StandardOpenOption.READ).use { it.force(true) } }
            true
        } finally {
            Files.deleteIfExists(temporary)
        }
    }.getOrDefault(false)

    private fun encodeAudit(id: String, outcome: String, entries: List<GcEntry>): ByteArray = buildString {
        append(AUDIT_HEADER).append('\n').append("1").append('\n')
        append(id).append('\n').append(outcome).append('\n').append(entries.size).append('\n')
        entries.sortedBy { it.sha256 }.forEach {
            append(it.sha256).append('\t').append(it.sizeBytes).append('\n')
        }
    }.toByteArray(StandardCharsets.UTF_8)

    private fun decodeAudit(bytes: ByteArray): PortableDataSnapshotGcAuditRecord? = runCatching {
        require(bytes.isNotEmpty() && bytes.size <= MAX_AUDIT_BYTES)
        val text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        require(text.endsWith("\n"))
        val lines = text.split('\n')
        require(lines.size >= 6 && lines[0] == AUDIT_HEADER && lines[1] == "1")
        val id = lines[2]
        require(id.matches(Regex("[a-f0-9]{32}")))
        val outcome = lines[3]
        require(outcome == "COMMITTED" || outcome == "ROLLED_BACK")
        val count = lines[4].toInt()
        require(count in 1..MAX_OBJECTS && lines.size == count + 6)
        val entries = lines.subList(5, 5 + count).map { line ->
            val fields = line.split('\t')
            require(fields.size == 2 && HASH.matches(fields[0]))
            val size = fields[1].toLong()
            require(size >= 0L && size.toString() == fields[1])
            GcEntry(fields[0], size, fields[0])
        }
        require(entries.map { it.sha256 } == entries.map { it.sha256 }.distinct().sorted())
        var total = 0L
        entries.forEach {
            require(total <= Long.MAX_VALUE - it.sizeBytes)
            total += it.sizeBytes
        }
        PortableDataSnapshotGcAuditRecord(id, outcome, entries.map { it.sha256 }, total)
    }.getOrNull()

    private fun deleteEmptyTransaction(transaction: Path) {
        val payload = transaction.resolve("objects")
        if (Files.exists(payload, LinkOption.NOFOLLOW_LINKS)) {
            require(safeDirectory(payload, transaction))
            Files.list(payload).use { require(it.findAny().isEmpty) }
            Files.delete(payload)
        }
        Files.deleteIfExists(transaction.resolve("journal.orion"))
        Files.deleteIfExists(transaction.resolve("COMMITTED"))
        Files.delete(transaction)
    }

    private fun scan(maxHashBytes: Long): ScanResult {
        if (maxHashBytes !in 0..(64L * 1024 * 1024 * 1024)) return ScanResult.failure(
            PortableDataSnapshotGcStatus.SCAN_INCOMPLETE, "Object hash budget is invalid.")
        val manifestPaths = Files.list(manifestsRoot).use { it.toList() }
        if (manifestPaths.size > MAX_MANIFESTS) return ScanResult.failure(
            PortableDataSnapshotGcStatus.SCAN_INCOMPLETE, "Manifest scan limit reached.")
        val manifests = mutableListOf<PortableDataVersionManifest>()
        val manifestFingerprints = mutableListOf<String>()
        if (manifestTrustVerifier != null &&
            !manifestTrustVerifier.trustDomainId.matches(Regex("[a-f0-9]{64}"))) {
            return ScanResult.failure(PortableDataSnapshotGcStatus.TRUST_REQUIRED,
                "Configured manifest trust-domain fingerprint is invalid.")
        }
        var manifestsTrusted = false
        var totalManifestBytes = 0L
        var totalManifestEntries = 0
        for (path in manifestPaths) {
            val name = path.fileName.toString()
            if (!name.matches(Regex("[a-f0-9]{32}\\.manifest")) || !safeFile(path, manifestsRoot))
                return ScanResult.failure(PortableDataSnapshotGcStatus.INVALID_HISTORY,
                    "Manifest directory contains a temporary, symbolic or non-canonical entry.")
            val manifestSize = Files.size(path)
            if (manifestSize > MAX_TOTAL_MANIFEST_BYTES - totalManifestBytes) return ScanResult.failure(
                PortableDataSnapshotGcStatus.SCAN_INCOMPLETE, "Total manifest byte budget reached.")
            totalManifestBytes += manifestSize
            val bytes = readBounded(path, MAX_MANIFEST_BYTES)
                ?: return ScanResult.failure(PortableDataSnapshotGcStatus.INVALID_HISTORY,
                    "Snapshot manifest is unreadable or oversized.")
            val manifest = PortableDataVersionManifestCodec.decode(bytes)
                ?: return ScanResult.failure(PortableDataSnapshotGcStatus.INVALID_HISTORY,
                    "Snapshot manifest is malformed.")
            if (name != "${manifest.snapshotId}.manifest") return ScanResult.failure(
                PortableDataSnapshotGcStatus.INVALID_HISTORY, "Manifest filename and identifier differ.")
            if (manifestTrustVerifier != null &&
                !manifestTrustVerifier.verify(manifest.snapshotId, bytes)) {
                return ScanResult.failure(PortableDataSnapshotGcStatus.TRUST_REQUIRED,
                    "A snapshot manifest lacks a valid signature from the independently pinned trust key.")
            }
            totalManifestEntries += manifest.files.size
            if (totalManifestEntries > MAX_OBJECTS) return ScanResult.failure(
                PortableDataSnapshotGcStatus.SCAN_INCOMPLETE, "Aggregate manifest entry limit reached.")
            manifests += manifest
            manifestFingerprints += "${manifest.snapshotId}:${sha256(bytes)}"
        }
        val ordered = manifests.sortedBy { it.generation }
        if (ordered.map { it.generation }.distinct().size != ordered.size ||
            ordered.map { it.snapshotId }.distinct().size != ordered.size ||
            ordered.indices.any { index ->
                ordered[index].parentSnapshotId != if (index == 0) null else ordered[index - 1].snapshotId
            }) return ScanResult.failure(PortableDataSnapshotGcStatus.INVALID_HISTORY,
            "Snapshot parent history is inconsistent.")
        val highestGeneration = ordered.maxOfOrNull { it.generation } ?: 0L
        manifestsTrusted = manifestTrustVerifier?.verifyHistory(
            ordered.map { it.snapshotId }, highestGeneration
        ) == true
        if (!manifestsTrusted) return ScanResult.failure(
            PortableDataSnapshotGcStatus.TRUST_REQUIRED,
            "Complete snapshot history is not anchored by independently protected monotonic state."
        )

        val references = linkedMapOf<String, Long>()
        for (manifest in manifests) for (expected in manifest.files.values) {
            val previous = references.putIfAbsent(expected.sha256, expected.sizeBytes)
            if (previous != null && previous != expected.sizeBytes) return ScanResult.failure(
                PortableDataSnapshotGcStatus.INTEGRITY_FAILURE,
                "One content hash is declared with conflicting sizes.")
        }
        var hashedBytes = 0L
        for ((hash, size) in references) {
            if (size > maxHashBytes - hashedBytes) return ScanResult.failure(
                PortableDataSnapshotGcStatus.SCAN_INCOMPLETE, "Object hash verification budget reached.")
            hashedBytes += size
            if (!verifyObject(objectsRoot.resolve("$hash.blob"), size, hash))
                return ScanResult.failure(PortableDataSnapshotGcStatus.INTEGRITY_FAILURE,
                    "A referenced snapshot object is missing, unsafe or corrupt.")
        }
        val paths = Files.list(objectsRoot).use { it.toList() }
        if (paths.size > MAX_OBJECTS) return ScanResult.failure(
            PortableDataSnapshotGcStatus.SCAN_INCOMPLETE, "Object scan limit reached.")
        val candidates = mutableListOf<PortableDataSnapshotObjectCandidate>()
        for (path in paths) {
            val name = path.fileName.toString()
            if (!name.matches(Regex("[a-f0-9]{64}\\.blob")) || !safeFile(path, objectsRoot))
                return ScanResult.failure(PortableDataSnapshotGcStatus.INVALID_STORE,
                    "Object store contains a temporary, symbolic or non-canonical entry.")
            val hash = name.removeSuffix(".blob")
            val size = Files.size(path)
            val modified = Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis()
            if (hash !in references) {
                if (size > maxHashBytes - hashedBytes) return ScanResult.failure(
                    PortableDataSnapshotGcStatus.SCAN_INCOMPLETE, "Orphan object hash verification budget reached.")
                hashedBytes += size
                if (!verifyObject(path, size, hash)) return ScanResult.failure(
                    PortableDataSnapshotGcStatus.INTEGRITY_FAILURE,
                    "An unreferenced object does not match its content-addressed filename.")
            }
            candidates += PortableDataSnapshotObjectCandidate(
                hash, size, modified, hash in references, false
            )
        }
        return ScanResult(
            PortableDataSnapshotGcStatus.READY, references, candidates,
            manifestFingerprints.sorted(), manifestsTrusted,
            if (manifestsTrusted) "Snapshot and object inventory verified against the configured trust policy."
            else "Snapshot and object inventory inspected, but manifest authenticity is not established."
        )
    }

    private fun verifyStore() {
        require(safeDirectory(root, snapshotRoot) &&
            safeDirectory(snapshotRoot, objectsRoot) &&
            safeDirectory(snapshotRoot, manifestsRoot))
    }

    private fun hasPendingTransactions(): Boolean =
        Files.exists(quarantineRoot, LinkOption.NOFOLLOW_LINKS) &&
            (if (!safeDirectory(quarantineRoot, snapshotRoot)) true
             else Files.list(quarantineRoot).use { it.findAny().isPresent })

    private fun readJournal(transaction: Path): Pair<String, List<GcEntry>>? = runCatching {
        val file = transaction.resolve("journal.orion")
        require(safeFile(file, transaction))
        val bytes = readBounded(file, MAX_JOURNAL_BYTES) ?: error("Invalid GC journal size.")
        val text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        require(text.endsWith("\n"))
        val lines = text.split('\n')
        require(lines.size >= 5 && lines[0] == JOURNAL_HEADER && lines[1] == "1")
        val id = lines[2]
        require(id == transaction.fileName.toString())
        val count = lines[3].toInt()
        require(count in 1..MAX_OBJECTS && lines.size == count + 5)
        val entries = lines.subList(4, 4 + count).map { line ->
            val fields = line.split('\t')
            require(fields.size == 3 && HASH.matches(fields[0]))
            val size = fields[1].toLong()
            require(size >= 0 && size.toString() == fields[1] && fields[2] == fields[0])
            GcEntry(fields[0], size, fields[2])
        }
        require(entries.map { it.sha256 }.distinct().size == entries.size)
        id to entries
    }.getOrNull()

    private fun encodeJournal(id: String, entries: List<GcEntry>): ByteArray = buildString {
        append(JOURNAL_HEADER).append('\n').append("1").append('\n')
        append(id).append('\n').append(entries.size).append('\n')
        entries.sortedBy { it.sha256 }.forEach {
            append(it.sha256).append('\t').append(it.sizeBytes).append('\t').append(it.sha256).append('\n')
        }
    }.toByteArray(StandardCharsets.UTF_8)

    private fun writeDurableNew(path: Path, bytes: ByteArray) {
        FileChannel.open(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
        runCatching { FileChannel.open(path.parent, StandardOpenOption.READ).use { it.force(true) } }
    }

    private fun atomicMove(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (failure: AtomicMoveNotSupportedException) {
            throw IllegalStateException("Atomic quarantine move is unavailable.", failure)
        }
    }

    private fun verifyObject(path: Path, expectedSize: Long, expectedHash: String): Boolean {
        if (!safeFile(path, path.parent)) return false
        val actualSize = runCatching { Files.size(path) }.getOrNull() ?: return false
        if (actualSize != expectedSize) return false
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        return runCatching {
            Files.newInputStream(path).use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    if (total > expectedSize - count) return false
                    digest.update(buffer, 0, count)
                    total += count
                }
            }
            total == expectedSize && digest.digest().joinToString("") { "%02x".format(it) } == expectedHash
        }.getOrDefault(false)
    }

    private fun readBounded(path: Path, maxBytes: Int): ByteArray? {
        if (!safeFile(path, path.parent)) return null
        val size = runCatching { Files.size(path) }.getOrNull() ?: return null
        if (size !in 1..maxBytes.toLong()) return null
        return runCatching { Files.readAllBytes(path) }.getOrNull()?.takeIf { it.size.toLong() == size }
    }

    private fun safeDirectory(path: Path, parent: Path): Boolean =
        !Files.isSymbolicLink(path) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) &&
            runCatching { path.toRealPath().startsWith(parent.toRealPath()) }.getOrDefault(false)

    private fun safeFile(path: Path, parent: Path): Boolean =
        !Files.isSymbolicLink(path) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            runCatching { path.toRealPath().startsWith(parent.toRealPath()) }.getOrDefault(false)

    private fun fingerprint(
        manifests: List<String>,
        candidates: List<PortableDataSnapshotObjectCandidate>,
        nowEpochMillis: Long,
        minimumAgeMillis: Long,
        maxEligibleBytes: Long,
        maxHashBytes: Long,
        trustDomainId: String
    ): String {
        val canonical = buildString {
            append("P:").append(nowEpochMillis).append(':').append(minimumAgeMillis)
                .append(':').append(maxEligibleBytes).append(':').append(maxHashBytes)
                .append(':').append(trustDomainId).append('\n')
            manifests.sorted().forEach { append("M:").append(it).append('\n') }
            candidates.sortedBy { it.sha256 }.forEach {
                append("O:").append(it.sha256).append(':').append(it.sizeBytes).append(':')
                    .append(it.lastModifiedEpochMillis ?: -1L).append(':').append(it.referenced).append('\n')
            }
        }
        return sha256(canonical.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(StandardCharsets.UTF_8), b.toByteArray(StandardCharsets.UTF_8))

    private fun previewFailure(status: PortableDataSnapshotGcStatus, detail: String) =
        PortableDataSnapshotGcPreview(status, emptyList(), 0L, 0, 0, null, null, detail)

    private fun result(status: PortableDataSnapshotGcStatus, detail: String) =
        PortableDataSnapshotGcResult(status, detail = detail)

    private data class GcEntry(val sha256: String, val sizeBytes: Long, val expectedHash: String)
    private data class ScanResult(
        val status: PortableDataSnapshotGcStatus,
        val references: Map<String, Long>,
        val candidates: List<PortableDataSnapshotObjectCandidate>,
        val manifestFingerprints: List<String>,
        val manifestsTrusted: Boolean,
        val detail: String
    ) {
        companion object {
            fun failure(status: PortableDataSnapshotGcStatus, detail: String) =
                ScanResult(status, emptyMap(), emptyList(), emptyList(), false, detail)
        }
    }

    companion object {
        const val DEFAULT_MINIMUM_AGE_MILLIS = 7L * 24 * 60 * 60 * 1000
        const val DEFAULT_MAX_HASH_BYTES = 16L * 1024 * 1024 * 1024
        private const val MAX_MANIFESTS = 10_000
        private const val MAX_OBJECTS = 100_000
        private const val MAX_TRANSACTIONS = 128
        private const val MAX_MANIFEST_BYTES = 1_048_576
        private const val MAX_TOTAL_MANIFEST_BYTES = 64L * 1024 * 1024
        private const val MAX_JOURNAL_BYTES = 8 * 1024 * 1024
        private const val MAX_AUDIT_BYTES = 8 * 1024 * 1024
        private const val MAX_AUDIT_RECORDS = 100_000
        private const val BUFFER_SIZE = 64 * 1024
        private const val JOURNAL_HEADER = "ORION-SNAPSHOT-GC"
        private const val AUDIT_HEADER = "ORION-SNAPSHOT-GC-AUDIT"
        private val HASH = Regex("[a-f0-9]{64}")
    }
}
