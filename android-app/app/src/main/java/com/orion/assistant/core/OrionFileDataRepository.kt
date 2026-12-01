package com.orion.assistant.core

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID

/**
 * Shared durable DATA root for ORION memory and knowledge.
 * UTF-8 TSV/Base64URL format; Android-framework independent.
 *
 * App-private persistence only: this is neither encryption nor cross-device sync.
 * Do not persist sensitive data until the Keystore-backed layer is connected.
 */
class OrionFileDataStore(dataRoot: File) {
    private val root = File(dataRoot, "data")
    private val memoryFile = File(File(root, "memory"), "memory.tsv")
    private val knowledgeFile = File(File(root, "knowledge"), "knowledge.tsv")

    val memoryRepository: OrionMemoryRepository = FileRepository(memoryFile)
    val knowledgeRepository: OrionKnowledgeRepository = FileRepository(knowledgeFile)

    fun remember(title: String, content: String, source: String? = "user"): Boolean =
        append(memoryFile, title, content, source)

    fun learn(title: String, content: String, source: String): Boolean =
        append(knowledgeFile, title, content, source)

    fun counts(): Pair<Int, Int> = synchronized(lock) {
        read(memoryFile).size to read(knowledgeFile).size
    }

    fun listMemory(limit: Int = 100): List<OrionKnowledgeItem> = synchronized(lock) {
        if (limit <= 0) emptyList() else read(memoryFile).takeLast(limit)
    }

    fun listKnowledge(limit: Int = 100): List<OrionKnowledgeItem> = synchronized(lock) {
        if (limit <= 0) emptyList() else read(knowledgeFile).takeLast(limit)
    }

    fun clearMemory(): Boolean = synchronized(lock) {
        !memoryFile.exists() || memoryFile.delete()
    }

    fun clearKnowledge(): Boolean = synchronized(lock) {
        !knowledgeFile.exists() || knowledgeFile.delete()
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
            file.appendText(line + "\n", Charsets.UTF_8)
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
        val terms = tokens(query)
        if (terms.isEmpty()) return emptyList()
        return synchronized(lock) {
            read(file).mapNotNull { item ->
                val titleTerms = tokens(item.title)
                val bodyTerms = tokens(item.content)
                val score = terms.sumOf { term ->
                    (if (term in titleTerms) 3 else 0) +
                        (if (term in bodyTerms) 1 else 0)
                }
                if (score == 0) null else score to item
            }.sortedByDescending { it.first }
                .take(limit)
                .map { it.second }
        }
    }

    private fun read(file: File): List<OrionKnowledgeItem> {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines(Charsets.UTF_8).mapNotNull { line ->
                val fields = line.split('\t')
                if (fields.size != 4) null else runCatching {
                    OrionKnowledgeItem(
                        title = decode(fields[1]),
                        content = decode(fields[2]),
                        source = decode(fields[3]).ifBlank { null }
                    )
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    private fun tokens(value: String): Set<String> =
        value.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
            .toSet()

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decode(value: String): String =
        String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)

    private val lock = Any()
}
