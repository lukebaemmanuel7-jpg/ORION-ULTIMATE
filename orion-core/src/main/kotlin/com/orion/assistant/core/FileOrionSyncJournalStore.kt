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
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID

/**
 * Crash-conscious JVM/Android-compatible sync outbox store.
 *
 * Writes a bounded, versioned, checksummed snapshot to a private sibling file,
 * fsyncs it, then requires an atomic rename. It stores metadata only, never payloads.
 * Encryption at rest and cross-process locking must be supplied by the host adapter.
 */
class FileOrionSyncJournalStore(
    directory: Path,
    private val fileName: String = "sync-journal.bin",
    private val maxEntries: Int = OrionSyncJournal.DEFAULT_CAPACITY
) : OrionSyncJournalStore {
    private val root: Path
    private val file: Path

    init {
        require(fileName.matches(Regex("[A-Za-z0-9._-]{1,80}")) && !fileName.startsWith("."))
        require(maxEntries in 1..OrionSyncJournal.MAX_CAPACITY)
        val requestedRoot = directory.toAbsolutePath().normalize()
        // Check the caller-selected path before canonicalization: toRealPath()
        // follows a symlink and would otherwise hide that the root was redirected.
        require(!Files.exists(requestedRoot, LinkOption.NOFOLLOW_LINKS) ||
            (!Files.isSymbolicLink(requestedRoot) &&
                Files.isDirectory(requestedRoot, LinkOption.NOFOLLOW_LINKS)))
        Files.createDirectories(requestedRoot)
        var cursor: Path? = requestedRoot
        while (cursor != null) {
            require(!Files.isSymbolicLink(cursor)) { "Sync journal path contains a symbolic link." }
            cursor = cursor.parent
        }
        root = requestedRoot.toRealPath()
        file = root.resolve(fileName)
        require(file.parent == root)
    }

    @Synchronized
    override fun loadAll(): List<OrionSyncJournalEntry> {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(file))
        val size = Files.size(file)
        require(size in MIN_FILE_BYTES.toLong()..MAX_FILE_BYTES.toLong())
        val bytes = Files.readAllBytes(file)
        val body = bytes.copyOfRange(0, bytes.size - CHECKSUM_BYTES)
        val expected = MessageDigest.getInstance("SHA-256").digest(body)
        require(MessageDigest.isEqual(expected, bytes.copyOfRange(bytes.size - CHECKSUM_BYTES, bytes.size)))
        val input = DataInputStream(ByteArrayInputStream(body))
        val magic = ByteArray(MAGIC.size).also(input::readFully)
        require(magic.contentEquals(MAGIC) && input.readInt() == VERSION)
        val count = input.readInt()
        require(count in 0..maxEntries)
        val result = ArrayList<OrionSyncJournalEntry>(count)
        repeat(count) {
            val id = input.readBoundedString(120)
            val peer = input.readBoundedString(80)
            val batchIndex = input.readInt()
            val digest = input.readBoundedString(64)
            val itemCount = input.readInt()
            require(itemCount in 1..OrionSyncJournal.MAX_ITEMS_HARD_LIMIT)
            val itemIds = List(itemCount) { input.readBoundedString(128) }
            val state = OrionSyncJournalState.valueOf(input.readBoundedString(24))
            val attempts = input.readInt()
            val created = input.readLong()
            val updated = input.readLong()
            val nextAttempt = input.readLong()
            val error = if (input.readBoolean()) input.readBoundedString(64) else null
            result += OrionSyncJournalEntry(id, peer, batchIndex, digest, itemIds, state,
                attempts, created, updated, nextAttempt, error)
        }
        require(input.available() == 0)
        require(result.map { it.id }.distinct().size == result.size)
        require(result.all(::validEntry))
        return result
    }

    @Synchronized
    override fun put(entry: OrionSyncJournalEntry): Boolean = runCatching {
        require(validEntry(entry))
        val current = loadAll().associateBy { it.id }.toMutableMap()
        require(entry.id in current || current.size < maxEntries)
        current[entry.id] = entry
        writeSnapshot(current.values.sortedWith(compareBy<OrionSyncJournalEntry> { it.createdAtEpochSeconds }.thenBy { it.id }))
    }.isSuccess

    @Synchronized
    override fun remove(id: String): Boolean = runCatching {
        val current = loadAll().associateBy { it.id }.toMutableMap()
        if (current.remove(id) == null) return false
        writeSnapshot(current.values.sortedWith(compareBy<OrionSyncJournalEntry> { it.createdAtEpochSeconds }.thenBy { it.id }))
    }.isSuccess

    private fun writeSnapshot(entries: List<OrionSyncJournalEntry>) {
        require(entries.size <= maxEntries && entries.all(::validEntry))
        val bodyBuffer = ByteArrayOutputStream()
        DataOutputStream(bodyBuffer).use { out ->
            out.write(MAGIC); out.writeInt(VERSION); out.writeInt(entries.size)
            entries.forEach { e ->
                out.writeBoundedString(e.id, 120)
                out.writeBoundedString(e.peerDeviceId, 80)
                out.writeInt(e.batchIndex)
                out.writeBoundedString(e.batchDigest, 64)
                out.writeInt(e.itemIds.size)
                e.itemIds.forEach { out.writeBoundedString(it, 128) }
                out.writeBoundedString(e.state.name, 24)
                out.writeInt(e.attempts)
                out.writeLong(e.createdAtEpochSeconds)
                out.writeLong(e.updatedAtEpochSeconds)
                out.writeLong(e.nextAttemptAtEpochSeconds)
                out.writeBoolean(e.lastErrorCode != null)
                e.lastErrorCode?.let { out.writeBoundedString(it, 64) }
            }
        }
        val body = bodyBuffer.toByteArray()
        val bytes = body + MessageDigest.getInstance("SHA-256").digest(body)
        require(bytes.size <= MAX_FILE_BYTES)
        val temp = root.resolve(".$fileName.${UUID.randomUUID()}.tmp")
        try {
            FileChannel.open(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            // Fail closed on filesystems without atomic replacement; never downgrade silently.
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            runCatching { FileChannel.open(root, StandardOpenOption.READ).use { it.force(true) } }
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun validEntry(e: OrionSyncJournalEntry): Boolean =
        e.id.matches(Regex("[A-Za-z0-9_.:-]{8,120}")) &&
            e.peerDeviceId.matches(Regex("[A-Za-z0-9._-]{8,80}")) &&
            e.batchIndex in 0..1_000_000 && e.batchDigest.matches(Regex("[a-f0-9]{64}")) &&
            e.itemIds.isNotEmpty() && e.itemIds.size <= OrionSyncJournal.MAX_ITEMS_HARD_LIMIT &&
            e.itemIds.distinct().size == e.itemIds.size &&
            e.itemIds.all { it.matches(Regex("[A-Za-z0-9_.:-]{1,128}")) } &&
            e.attempts in 0..OrionSyncJournal.MAX_ATTEMPTS_HARD_LIMIT &&
            e.createdAtEpochSeconds > 0 && e.updatedAtEpochSeconds >= e.createdAtEpochSeconds &&
            e.nextAttemptAtEpochSeconds >= e.createdAtEpochSeconds &&
            (e.lastErrorCode == null || e.lastErrorCode.matches(Regex("[A-Z][A-Z0-9_]{1,63}")))

    private fun DataOutputStream.writeBoundedString(value: String, maxBytes: Int) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= maxBytes)
        writeInt(bytes.size); write(bytes)
    }

    private fun DataInputStream.readBoundedString(maxBytes: Int): String {
        val size = readInt()
        require(size in 0..maxBytes && size <= available())
        val bytes = ByteArray(size).also(::readFully)
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }

    companion object {
        private val MAGIC = byteArrayOf(0x4f, 0x52, 0x53, 0x4a, 0x31)
        private const val VERSION = 1
        private const val CHECKSUM_BYTES = 32
        private const val MAX_FILE_BYTES = 8 * 1024 * 1024
        private const val MIN_FILE_BYTES = 5 + 4 + 4 + 32
    }
}
