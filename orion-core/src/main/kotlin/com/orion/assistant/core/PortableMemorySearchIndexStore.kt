package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

data class PortableMemorySearchIndexSnapshot(
    val generation: Long,
    val sourceDigest: String,
    val postings: Map<String, Set<String>>
)

/**
 * Rebuildable persistent inverted index. Memory records remain the source of truth:
 * a missing, corrupt or stale index is never interpreted as missing memory.
 */
class PortableMemorySearchIndexStore(rootDirectory: Path) {
    private val root: Path
    private val dataRoot: Path
    private val indexDirectory: Path
    private val stagingRoot: Path
    private val indexFile: Path
    private val lock: PortableDataRootLock

    init {
        require(!Files.isSymbolicLink(rootDirectory)) { "Memory index root cannot be a symbolic link." }
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        setPrivateDirectory(root)
        dataRoot = root.resolve("data")
        stagingRoot = root.resolve(".orion-staging")
        ensureDirectory(dataRoot)
        ensureDirectory(stagingRoot)
        indexDirectory = dataRoot.resolve("index")
        ensureDirectory(indexDirectory)
        indexFile = indexDirectory.resolve("memory-search-index.v1")
        lock = PortableDataRootLock(root, stagingRoot)
    }

    /** Rebuilds the entire index from a verified repository snapshot. */
    fun rebuild(records: Collection<MemoryRecord>): PortableMemorySearchIndexSnapshot {
        require(records.size <= MAX_RECORDS)
        require(records.map { it.id }.toSet().size == records.size) { "Duplicate memory IDs." }
        require(records.all(::validRecordReference)) { "Invalid memory record metadata." }
        val postings = sortedMapOf<String, MutableSet<String>>()
        records.forEach { record ->
            tokenize(record.subject + " " + record.content + " " + record.tags.joinToString(" "))
                .forEach { token -> postings.getOrPut(token) { sortedSetOf() }.add(record.id) }
        }
        require(postings.size <= MAX_TOKENS)
        val digest = sourceDigest(records)
        return lock.acquire().use {
            val previous = readUnlocked()
            val generation = (previous?.generation ?: 0L) + 1L
            val snapshot = PortableMemorySearchIndexSnapshot(
                generation, digest, postings.mapValues { it.value.toSortedSet() }
            )
            publish(snapshot)
            snapshot
        }
    }

    /** Null means absent/corrupt/unsupported index; caller should rebuild from records. */
    fun load(): PortableMemorySearchIndexSnapshot? = lock.acquire().use { readUnlocked() }

    /**
     * Candidate IDs for AND-style token matching. Empty result is not proof that
     * no memory exists unless sourceDigest has first been compared with live records.
     */
    /**
     * Returns null when the index is absent, corrupt or stale. An empty list
     * is returned only after the caller-provided live-record digest matches.
     */
    fun candidateIds(
        query: String,
        expectedSourceDigest: String,
        limit: Int = 100
    ): List<String>? {
        if (limit !in 1..10_000 || !HASH_PATTERN.matches(expectedSourceDigest)) return null
        val snapshot = load() ?: return null
        if (snapshot.sourceDigest != expectedSourceDigest) return null
        val tokens = tokenize(query).distinct()
        if (tokens.isEmpty()) return emptyList()
        val lists = tokens.map { snapshot.postings[it] ?: return emptyList() }
        return lists.drop(1).fold(lists.first().toSet()) { acc, next -> acc intersect next }
            .sorted().take(limit)
    }

    fun sourceDigest(records: Collection<MemoryRecord>): String = sourceDigestInternal(records)

    private fun sourceDigestInternal(records: Collection<MemoryRecord>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        records.sortedBy { it.id }.forEach { record ->
            val fields = listOf(
                record.id, record.domain.name, record.category, record.fingerprint, record.subject, record.content,
                record.tags.sorted().joinToString("\u0000")
            )
            fields.forEach { field ->
                val raw = field.toByteArray(StandardCharsets.UTF_8)
                digest.update(ByteBuffer.allocate(4).putInt(raw.size).array())
                digest.update(raw)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun publish(snapshot: PortableMemorySearchIndexSnapshot) {
        val bytes = encode(snapshot)
        val temporary = indexDirectory.resolve(".memory-index-${UUID.randomUUID()}.tmp")
        try {
            FileChannel.open(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { channel ->
                setPrivateFile(temporary)
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            Files.move(temporary, indexFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            setPrivateFile(indexFile)
            runCatching { FileChannel.open(indexDirectory, StandardOpenOption.READ).use { it.force(true) } }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun readUnlocked(): PortableMemorySearchIndexSnapshot? = runCatching {
        if (!Files.exists(indexFile, LinkOption.NOFOLLOW_LINKS)) return null
        require(!Files.isSymbolicLink(indexFile) && Files.isRegularFile(indexFile, LinkOption.NOFOLLOW_LINKS))
        require(Files.size(indexFile) in (MAGIC.size + 4 + 8 + 64 + 32)..MAX_INDEX_BYTES.toLong())
        decode(Files.readAllBytes(indexFile))
    }.getOrNull()

    private fun encode(snapshot: PortableMemorySearchIndexSnapshot): ByteArray {
        require(snapshot.generation > 0 && HASH_PATTERN.matches(snapshot.sourceDigest))
        require(snapshot.postings.size <= MAX_TOKENS)
        val body = ByteArrayOutputStream()
        DataOutputStream(body).use { out ->
            out.write(MAGIC)
            out.writeInt(VERSION)
            out.writeLong(snapshot.generation)
            out.writeString(snapshot.sourceDigest, 64)
            out.writeInt(snapshot.postings.size)
            snapshot.postings.toSortedMap().forEach { (token, ids) ->
                require(TOKEN_PATTERN.matches(token) && ids.size <= MAX_RECORDS)
                out.writeString(token, 64)
                out.writeInt(ids.size)
                ids.toSortedSet().forEach { id ->
                    require(ID_PATTERN.matches(id))
                    out.writeString(id, 32)
                }
            }
        }
        val raw = body.toByteArray()
        require(raw.size + 32 <= MAX_INDEX_BYTES)
        return raw + MessageDigest.getInstance("SHA-256").digest(raw)
    }

    private fun decode(bytes: ByteArray): PortableMemorySearchIndexSnapshot {
        require(bytes.size in (MAGIC.size + 4 + 8 + 4 + 32 + 32)..MAX_INDEX_BYTES)
        val body = bytes.copyOfRange(0, bytes.size - 32)
        require(MessageDigest.isEqual(bytes.copyOfRange(bytes.size - 32, bytes.size),
            MessageDigest.getInstance("SHA-256").digest(body)))
        DataInputStream(ByteArrayInputStream(body)).use { input ->
            val magic = ByteArray(MAGIC.size).also(input::readFully)
            require(magic.contentEquals(MAGIC) && input.readInt() == VERSION)
            val generation = input.readLong()
            require(generation > 0)
            val digest = input.readString(64)
            require(HASH_PATTERN.matches(digest))
            val count = input.readInt()
            require(count in 0..MAX_TOKENS)
            val postings = sortedMapOf<String, Set<String>>()
            var previousToken: String? = null
            repeat(count) {
                val token = input.readString(64)
                require(TOKEN_PATTERN.matches(token) && (previousToken == null || previousToken!! < token))
                previousToken = token
                val idCount = input.readInt()
                require(idCount in 0..MAX_RECORDS)
                val ids = sortedSetOf<String>()
                var previousId: String? = null
                repeat(idCount) {
                    val id = input.readString(32)
                    require(ID_PATTERN.matches(id) && (previousId == null || previousId!! < id))
                    previousId = id
                    require(ids.add(id))
                }
                postings[token] = ids
            }
            require(input.available() == 0)
            return PortableMemorySearchIndexSnapshot(generation, digest, postings)
        }
    }

    private fun DataOutputStream.writeString(value: String, max: Int) {
        val raw = value.toByteArray(StandardCharsets.UTF_8)
        require(raw.size <= max * 4)
        writeInt(raw.size)
        write(raw)
    }

    private fun DataInputStream.readString(max: Int): String {
        val size = readInt()
        require(size in 0..(max * 4) && size <= available())
        val raw = ByteArray(size).also(::readFully)
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(raw)).toString()
    }

    private fun ensureDirectory(path: Path) {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            require(!Files.isSymbolicLink(path) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
        } else Files.createDirectory(path)
        setPrivateDirectory(path)
    }

    private fun setPrivateDirectory(path: Path) {
        runCatching {
            Files.setPosixFilePermissions(
                path,
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE
                )
            )
        }
    }

    private fun setPrivateFile(path: Path) {
        runCatching {
            Files.setPosixFilePermissions(
                path,
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
            )
        }
    }

    private fun validRecordReference(record: MemoryRecord): Boolean =
        ID_PATTERN.matches(record.id) && HASH_PATTERN.matches(record.fingerprint) &&
            record.subject.isNotBlank() && record.content.isNotBlank()

    private fun tokenize(value: String): List<String> {
        val normalized = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return normalized.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && it.length <= 64 }.distinct()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        private val MAGIC = "ORION-MEMORY-INDEX".toByteArray(StandardCharsets.US_ASCII)
        private const val VERSION = 1
        private const val MAX_RECORDS = 100_000
        private const val MAX_TOKENS = 500_000
        private const val MAX_INDEX_BYTES = 64 * 1024 * 1024
        private val ID_PATTERN = Regex("[a-f0-9]{32}")
        private val HASH_PATTERN = Regex("[a-f0-9]{64}")
        private val TOKEN_PATTERN = Regex("[\\p{L}\\p{N}]{2,64}")
    }
}
