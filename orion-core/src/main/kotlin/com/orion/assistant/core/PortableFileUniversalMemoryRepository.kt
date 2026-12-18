package com.orion.assistant.core

import java.io.*
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.*
import java.security.MessageDigest
import java.util.UUID

/**
 * Durable portable adapter: <root>/data/<area>/<domain>/<id>.ormem.
 * The format is bounded, versioned, checksummed and atomically replaced.
 * Encryption at rest is deliberately delegated to platform adapters/key stores.
 */
class PortableFileUniversalMemoryRepository(rootDirectory: Path) : UniversalMemoryRepository {
    private val root: Path
    private val dataRoot: Path
    private val stagingRoot: Path
    private val lock: PortableDataRootLock

    init {
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        dataRoot = root.resolve("data")
        stagingRoot = root.resolve(".orion-staging")
        ensureDirectory(dataRoot)
        ensureDirectory(stagingRoot)
        lock = PortableDataRootLock(root, stagingRoot)
    }

    override fun upsert(record: MemoryRecord): Boolean = withLock {
        if (!validRecord(record)) return@withLock false
        val sameIdPaths = MemoryDomain.entries.map { domain -> domainDirectory(domain).resolve(record.id + ".ormem") }
            .filter { Files.exists(it, LinkOption.NOFOLLOW_LINKS) }
        if (sameIdPaths.any { path ->
                !safeRegularFile(path) || readRecord(path, MemoryDomain.entries.first { domain -> domainDirectory(domain).resolve(record.id + ".ormem") == path }, record.id) == null
            }) return@withLock false
        if (sameIdPaths.isNotEmpty() && sameIdPaths.singleOrNull()?.parent != domainDirectory(record.domain)) return@withLock false
        if (scanDomain(record.domain).any { it.fingerprint == record.fingerprint && it.id != record.id }) return@withLock false
        val target = recordPath(record)
        ensureParents(target.parent)
        val bytes = encode(record) ?: return@withLock false
        val temp = target.resolveSibling("." + target.fileName + "." + UUID.randomUUID() + ".tmp")
        try {
            FileChannel.open(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            true
        } catch (_: Exception) {
            runCatching { Files.deleteIfExists(temp) }
            false
        }
    }

    override fun get(id: String): MemoryRecord? = withLock {
        if (!ID_PATTERN.matches(id)) return@withLock null
        MemoryDomain.entries.firstNotNullOfOrNull { domain ->
            val path = domainDirectory(domain).resolve(id + ".ormem")
            if (!safeRegularFile(path)) null else readRecord(path, domain, id)
        }
    }

    override fun findByFingerprint(domain: MemoryDomain, fingerprint: String): MemoryRecord? = withLock {
        if (!HASH_PATTERN.matches(fingerprint)) return@withLock null
        scanDomain(domain).firstOrNull { it.fingerprint == fingerprint }
    }

    override fun search(request: MemorySearchRequest): List<MemoryRecord> = withLock {
        if (request.limit !in 1..10_000 || request.domains.isEmpty()) return@withLock emptyList()
        request.domains.asSequence().flatMap { scanDomain(it).asSequence() }
            .sortedWith(compareByDescending<MemoryRecord> { it.updatedAtEpochMillis }.thenBy { it.id })
            .take(request.limit).toList()
    }

    override fun delete(id: String): Boolean = withLock {
        if (!ID_PATTERN.matches(id)) return@withLock false
        val matches = MemoryDomain.entries.map { domain -> domainDirectory(domain).resolve(id + ".ormem") }
            .filter { Files.exists(it, LinkOption.NOFOLLOW_LINKS) }
        if (matches.size != 1) return@withLock false
        val target = matches.single()
        if (!safeRegularFile(target)) return@withLock false
        Files.delete(target)
        true
    }

    override fun deleteDomain(domain: MemoryDomain): Int = withLock {
        // Validate and decode the entire partition before moving its first record.
        val records = scanDomain(domain)
        if (records.isEmpty()) return@withLock 0
        val quarantine = stagingRoot.resolve("memory-delete-" + UUID.randomUUID())
        Files.createDirectory(quarantine)
        val moved = ArrayList<Pair<Path, Path>>()
        try {
            records.forEach { record ->
                val source = recordPath(record)
                require(safeRegularFile(source)) { "Unsafe memory file; deletion refused." }
                val target = quarantine.resolve(source.fileName.toString())
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
                moved += source to target
            }
        } catch (failure: Exception) {
            moved.asReversed().forEach { (source, target) ->
                runCatching { Files.move(target, source, StandardCopyOption.ATOMIC_MOVE) }
            }
            runCatching { Files.deleteIfExists(quarantine) }
            throw failure
        }
        // Remove the quarantined payloads after the whole partition has been
        // detached. Flash storage cannot promise forensic erasure, but no live
        // repository path or reusable staging copy is intentionally retained.
        moved.forEach { (_, target) -> Files.delete(target) }
        Files.delete(quarantine)
        moved.size
    }

    override fun count(domain: MemoryDomain?): Long = withLock {
        (domain?.let { listOf(it) } ?: MemoryDomain.entries).sumOf { scanDomain(it).size.toLong() }
    }

    private fun scanDomain(domain: MemoryDomain): List<MemoryRecord> {
        val directory = domainDirectory(domain)
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        require(!Files.isSymbolicLink(directory) && Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
        val output = ArrayList<MemoryRecord>()
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                val name = entry.fileName.toString()
                if (!name.endsWith(".ormem")) continue
                val id = name.removeSuffix(".ormem")
                require(ID_PATTERN.matches(id) && safeRegularFile(entry)) { "Unsafe memory entry." }
                output += readRecord(entry, domain, id) ?: error("Corrupt memory record.")
            }
        }
        return output
    }

    private fun readRecord(path: Path, domain: MemoryDomain, id: String): MemoryRecord? =
        runCatching {
            val bytes = Files.readAllBytes(path)
            require(bytes.size <= MAX_RECORD_BYTES)
            decode(bytes)?.also {
                require(it.domain == domain && it.id == id)
                require(semanticIdentityValid(it)) { "Memory semantic identity mismatch." }
            }
        }.getOrNull()

    private fun encode(record: MemoryRecord): ByteArray? =
        runCatching { PortableMemoryRecordCodec.encode(record) }.getOrNull()

    private fun decode(bytes: ByteArray): MemoryRecord? =
        runCatching { PortableMemoryRecordCodec.decode(bytes) }.getOrNull()

    private fun validRecord(r: MemoryRecord): Boolean =
        ID_PATTERN.matches(r.id) && HASH_PATTERN.matches(r.fingerprint) &&
        r.category.isNotBlank() && r.category.length <= 50 &&
        r.subject.isNotBlank() && r.subject.length <= 300 &&
        r.content.isNotBlank() && r.content.length <= 10_000 && r.source.length <= 1_000 &&
        r.tags.size <= 32 && r.tags.all { it.isNotBlank() && it.length <= 48 } &&
        r.createdAtEpochMillis >= 0 && r.updatedAtEpochMillis >= r.createdAtEpochMillis &&
        r.importance in 0..100 && semanticIdentityValid(r)

    private fun semanticIdentityValid(record: MemoryRecord): Boolean = runCatching {
        val normalized = java.text.Normalizer.normalize(
            "${record.category}|${record.subject}|${record.content}".lowercase(java.util.Locale.ROOT),
            java.text.Normalizer.Form.NFD
        ).replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[ \\t\\n\\x0B\\f\\r]+"), " ").trim()
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val expectedId = MessageDigest.getInstance("SHA-256")
            .digest("${record.domain.name}|${fingerprint}".toByteArray(StandardCharsets.UTF_8))
            .joinToString("").take(32)
        MessageDigest.isEqual(record.fingerprint.toByteArray(StandardCharsets.US_ASCII),
            fingerprint.toByteArray(StandardCharsets.US_ASCII)) &&
            MessageDigest.isEqual(record.id.toByteArray(StandardCharsets.US_ASCII),
                expectedId.toByteArray(StandardCharsets.US_ASCII))
    }.getOrDefault(false)

    private fun recordPath(r: MemoryRecord): Path = domainDirectory(r.domain).resolve(r.id + ".ormem")

    private fun domainDirectory(domain: MemoryDomain): Path {
        val area = dataRoot.resolve(domain.storageArea.directory)
        ensureDirectory(area)
        val directory = area.resolve(domain.name.lowercase(java.util.Locale.ROOT))
        ensureDirectory(directory)
        return directory
    }

    private fun ensureParents(directory: Path) {
        require(directory.startsWith(dataRoot))
        var current = dataRoot
        for (part in dataRoot.relativize(directory)) {
            current = current.resolve(part)
            ensureDirectory(current)
        }
    }

    private fun ensureDirectory(path: Path) {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            require(!Files.isSymbolicLink(path) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
        } else Files.createDirectory(path)
    }

    private fun safeRegularFile(path: Path): Boolean =
        Files.exists(path, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(path) &&
            Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            path.toRealPath().startsWith(dataRoot.toRealPath())

    private inline fun <T> withLock(block: () -> T): T = lock.acquire().use { block() }

    private fun DataOutputStream.writeString(value: String, maxChars: Int) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        require(value.length <= maxChars && bytes.size <= maxChars * 4)
        writeInt(bytes.size); write(bytes)
    }

    private fun DataInputStream.readString(maxChars: Int): String {
        val size = readInt()
        require(size in 0..(maxChars * 4) && size <= available())
        val bytes = ByteArray(size).also(::readFully)
        val value = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
        require(value.length <= maxChars)
        return value
    }

    companion object {
        private val MAGIC = "ORION-MEMORY".toByteArray(StandardCharsets.US_ASCII)
        private const val VERSION = 1
        private const val MAX_RECORD_BYTES = 64 * 1024
        private val ID_PATTERN = Regex("[a-f0-9]{32}")
        private val HASH_PATTERN = Regex("[a-f0-9]{64}")
    }
}
