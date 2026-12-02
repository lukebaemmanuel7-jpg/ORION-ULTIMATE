package com.orion.assistant.core

import java.io.File
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Base64
import java.util.UUID

/**
 * Shared durable DATA root for ORION memory and knowledge.
 * UTF-8 TSV/Base64URL records with an optional host-provided authenticated cipher.
 * Android supplies AES-GCM backed by Android Keystore; ciphertext is installation-bound.
 */
interface OrionDataCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(encrypted: ByteArray): ByteArray

    /** Authenticated context binds ciphertext to its DATA category and relative file path. */
    fun encrypt(plain: ByteArray, context: String): ByteArray = encrypt(plain)
    fun decrypt(encrypted: ByteArray, context: String): ByteArray = decrypt(encrypted)
}

data class OrionFileDataSnapshot(
    val memory: List<OrionKnowledgeItem>,
    val knowledge: List<OrionKnowledgeItem>,
    val conversationHistory: List<String>
)

class OrionFileDataStore(dataRoot: File, private val cipher: OrionDataCipher? = null) {
    val dataDirectory: File = File(dataRoot, "data")
    private val root = dataDirectory
    private val memoryFile = File(File(root, "memory"), "memory.tsv")
    private val knowledgeFile = File(File(root, "knowledge"), "knowledge.tsv")
    private val conversationFile = File(File(root, "conversations"), "history.tsv")

    val memoryRepository: OrionMemoryRepository = FileRepository(memoryFile)
    val knowledgeRepository: OrionKnowledgeRepository = FileRepository(knowledgeFile)

    fun remember(title: String, content: String, source: String? = "user"): Boolean =
        append(memoryFile, title, content, source)

    fun learn(title: String, content: String, source: String): Boolean =
        append(knowledgeFile, title, content, source)

    /** Bounded snapshot of portable file-backed DATA; ciphertext remains encrypted at rest. */
    fun snapshotForSync(): OrionFileDataSnapshot = synchronized(lock) {
        OrionFileDataSnapshot(
            memory = read(memoryFile).takeLast(10_000),
            knowledge = read(knowledgeFile).takeLast(10_000),
            conversationHistory = loadConversationHistory(200)
        )
    }

    /**
     * Merge portable DATA with rollback of all affected files if any encrypted
     * write fails. This is a local file transaction, not a network protocol.
     */
    fun mergeSyncSnapshot(snapshot: OrionFileDataSnapshot): Boolean = synchronized(lock) {
        if (snapshot.memory.size > 10_000 || snapshot.knowledge.size > 10_000 ||
            snapshot.conversationHistory.size > 200) return@synchronized false
        if ((snapshot.memory + snapshot.knowledge).any {
            it.title.isBlank() || it.content.isBlank() || it.title.length > 500 ||
                it.content.length > 20_000 || (it.source?.length ?: 0) > 2_000
        } || snapshot.conversationHistory.any { it.isBlank() || it.length > 2_000 }) {
            return@synchronized false
        }
        val affected = listOf(memoryFile, encryptedFileFor(memoryFile),
            knowledgeFile, encryptedFileFor(knowledgeFile),
            conversationFile, encryptedFileFor(conversationFile))
        val originals = affected.associateWith { file -> if (file.isFile) file.readBytes() else null }
        try {
            val mergedMemory = (read(memoryFile) + snapshot.memory)
                .distinctBy { listOf(it.title.lowercase(), it.content.lowercase(), it.source.orEmpty().lowercase()) }
                .takeLast(10_000)
            val mergedKnowledge = (read(knowledgeFile) + snapshot.knowledge)
                .distinctBy { listOf(it.title.lowercase(), it.content.lowercase(), it.source.orEmpty().lowercase()) }
                .takeLast(10_000)
            val mergedHistory = (loadConversationHistory(200) + snapshot.conversationHistory)
                .distinct().takeLast(200)
            writeText(memoryFile, encodeItems(mergedMemory))
            writeText(knowledgeFile, encodeItems(mergedKnowledge))
            writeText(conversationFile, if (mergedHistory.isEmpty()) "" else
                mergedHistory.joinToString("\n") { encode(it) } + "\n")
            true
        } catch (_: Exception) {
            originals.forEach { (file, bytes) ->
                runCatching {
                    if (bytes == null) file.delete() else {
                        file.parentFile?.mkdirs()
                        file.writeBytes(bytes)
                    }
                }
            }
            false
        }
    }

    private fun encodeItems(items: List<OrionKnowledgeItem>): String =
        if (items.isEmpty()) "" else items.joinToString("\n") { item ->
            listOf(UUID.randomUUID().toString(), item.title, item.content, item.source.orEmpty())
                .joinToString("\t") { encode(it) }
        } + "\n"

    fun counts(): Pair<Int, Int> = synchronized(lock) {
        read(memoryFile).size to read(knowledgeFile).size
    }

    fun listMemory(limit: Int = 100): List<OrionKnowledgeItem> = synchronized(lock) {
        if (limit <= 0) emptyList() else read(memoryFile).let { items -> items.drop((items.size - limit).coerceAtLeast(0)) }
    }

    fun listKnowledge(limit: Int = 100): List<OrionKnowledgeItem> = synchronized(lock) {
        if (limit <= 0) emptyList() else read(knowledgeFile).let { items -> items.drop((items.size - limit).coerceAtLeast(0)) }
    }

    /**
     * Load the single ordered conversation history shared by text and voice UI.
     * Entries are Base64URL-encoded one per line so arbitrary Unicode/newlines survive.
     */
    fun loadConversationHistory(limit: Int = 200): List<String> = synchronized(lock) {
        if (limit <= 0) return@synchronized emptyList()
        readText(conversationFile).lineSequence()
            .mapNotNull { line -> runCatching { decode(line) }.getOrNull() }
            .filter { it.isNotBlank() }
            .toList()
            .let { items -> items.drop((items.size - limit).coerceAtLeast(0)) }
    }

    /** Atomically replace the ordered history; callers own the retention policy. */
    fun saveConversationHistory(entries: List<String>, limit: Int = 200): Boolean =
        synchronized(lock) {
            if (limit <= 0) return@synchronized false
            val cleanEntries = entries.filter { it.isNotBlank() }.let { items -> items.drop((items.size - limit).coerceAtLeast(0)) }
            val parent = conversationFile.parentFile ?: return@synchronized false
            if (!parent.mkdirs() && !parent.isDirectory) return@synchronized false
            val payload = cleanEntries.joinToString("\n") { encode(it) }
            runCatching {
                writeText(conversationFile, if (payload.isEmpty()) "" else "$payload\n")
                true
            }.getOrDefault(false)
        }

    fun clearConversationHistory(): Boolean = saveConversationHistory(emptyList())

    fun clearMemory(): Boolean = synchronized(lock) {
        deleteStored(memoryFile)
    }

    fun clearKnowledge(): Boolean = synchronized(lock) {
        deleteStored(knowledgeFile)
    }

    private fun append(file: File, title: String, content: String, source: String?): Boolean =
        synchronized(lock) {
            val cleanTitle = title.trim()
            val cleanContent = content.trim()
            if (cleanTitle.isEmpty() || cleanContent.isEmpty()) return@synchronized false
            val existing = read(file)
            if (existing.any {
                it.title.equals(cleanTitle, true) &&
                    it.content.equals(cleanContent, true)
            }) return@synchronized false

            val line = listOf(
                UUID.randomUUID().toString(),
                cleanTitle,
                cleanContent,
                source.orEmpty()
            ).joinToString("\t") { encode(it) }
            check(file.parentFile?.mkdirs() != false || file.parentFile?.isDirectory == true)
            writeText(file, (readText(file).trimEnd() + "\n" + line + "\n").trimStart('\n'))
            true
        }

    private inner class FileRepository(private val file: File) :
        OrionMemoryRepository, OrionKnowledgeRepository {
        override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
            searchFile(file, query, limit)

        override fun save(item: OrionKnowledgeItem): Boolean =
            append(file, item.title, item.content, item.source)
    }

    private fun searchFile(file: File, query: String, limit: Int): List<OrionKnowledgeItem> {
        if (limit <= 0) return emptyList()
        val terms = tokens(query).filterNot { it in SEARCH_STOP_WORDS }.toSet()
        if (terms.isEmpty()) return emptyList()
        val normalizedQuery = normalizeSearchText(query)
        return synchronized(lock) {
            read(file).mapIndexedNotNull { index, item ->
                val titleTerms = tokens(item.title)
                val bodyTerms = tokens(item.content)
                val matchedTerms = terms.count { it in titleTerms || it in bodyTerms }
                if (matchedTerms == 0) {
                    null
                } else {
                    // Priorité au titre, puis à la couverture de la demande.
                    // L'ordre d'origine départage les scores égaux : le plus récent gagne.
                    val titleScore = terms.count { it in titleTerms } * 4
                    val bodyScore = terms.count { it in bodyTerms }
                    val coverageScore = matchedTerms * 3 / terms.size
                    val normalizedTitle = normalizeSearchText(item.title)
                    val normalizedBody = normalizeSearchText(item.content)
                    val phraseScore = when {
                        normalizedTitle.contains(normalizedQuery) -> 10
                        normalizedBody.contains(normalizedQuery) -> 5
                        else -> 0
                    }
                    (titleScore + bodyScore + coverageScore + phraseScore) to (index to item)
                }
            }.sortedWith(
                compareByDescending<Pair<Int, Pair<Int, OrionKnowledgeItem>>> { it.first }
                    .thenByDescending { it.second.first }
            ).take(limit).map { it.second.second }
        }
    }

    private fun read(file: File): List<OrionKnowledgeItem> {
        if (!file.isFile && (cipher == null || !encryptedFileFor(file).isFile)) return emptyList()
        return readText(file).lineSequence().mapNotNull { line ->
            val fields = line.split('\t')
            if (fields.size != 4) null else runCatching {
                OrionKnowledgeItem(
                    title = decode(fields[1]),
                    content = decode(fields[2]),
                    source = decode(fields[3]).ifBlank { null }
                )
            }.getOrNull()
        }.toList()
    }


    /** Encrypted file takes precedence. Plaintext is deleted only after encrypted migration succeeds. */
    private fun readText(legacyFile: File): String {
        val active = cipher ?: return if (legacyFile.isFile) legacyFile.readText(Charsets.UTF_8) else ""
        val encrypted = encryptedFileFor(legacyFile)
        if (encrypted.isFile) return String(active.decrypt(encrypted.readBytes(), dataContext(legacyFile)), Charsets.UTF_8)
        if (!legacyFile.isFile) return ""
        val bytes = legacyFile.readBytes()
        writeEncrypted(encrypted, active.encrypt(bytes, dataContext(legacyFile)))
        check(legacyFile.delete()) { "Encrypted DATA was written, but legacy plaintext could not be removed." }
        return String(bytes, Charsets.UTF_8)
    }

    private fun writeText(legacyFile: File, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val active = cipher
        if (active == null) writeEncrypted(legacyFile, bytes)
        else {
            writeEncrypted(encryptedFileFor(legacyFile), active.encrypt(bytes, dataContext(legacyFile)))
            if (legacyFile.isFile) check(legacyFile.delete()) {
                "Encrypted DATA was written, but legacy plaintext could not be removed."
            }
        }
    }

    private fun dataContext(file: File): String =
        file.relativeTo(dataDirectory).invariantSeparatorsPath

    private fun encryptedFileFor(file: File) =
        File(file.parentFile, file.nameWithoutExtension + ".enc")

    private fun deleteStored(file: File): Boolean {
        val encrypted = encryptedFileFor(file)
        return (!file.exists() || file.delete()) && (!encrypted.exists() || encrypted.delete())
    }

    private fun writeEncrypted(destination: File, bytes: ByteArray) {
        val parent = destination.parentFile ?: error("DATA file has no parent.")
        check(parent.mkdirs() || parent.isDirectory) { "Cannot create DATA directory." }
        val temporary = File(parent, destination.name + ".tmp")
        try {
            java.io.FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            try {
                java.nio.file.Files.move(temporary.toPath(), destination.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                java.nio.file.Files.move(temporary.toPath(), destination.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } finally { temporary.delete() }
    }

    /**
     * Normalize accents before tokenization so French queries work whether
     * the user types accents or not (e.g. "telecommunication" / "télécommunication").
     * This remains lexical retrieval; it does not claim semantic understanding.
     */
    private fun normalizeSearchText(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun tokens(value: String): Set<String> =
        normalizeSearchText(value)
            .split(' ')
            .filter { it.length >= 2 }
            .toSet()

    private companion object {
        val SEARCH_STOP_WORDS = setOf(
            "a", "au", "aux", "avec", "ce", "ces", "dans", "de", "des", "du",
            "elle", "en", "et", "eux", "il", "ils", "je", "la", "le", "les",
            "leur", "lui", "ma", "mais", "me", "mes", "moi", "mon", "ne", "nos",
            "notre", "nous", "on", "ou", "par", "pas", "pour", "que", "qui",
            "sa", "se", "ses", "son", "sur", "ta", "te", "tes", "toi", "ton",
            "tu", "un", "une", "vos", "votre", "vous", "y"
        )
    }

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decode(value: String): String =
        String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)

    private val lock = Any()
}
