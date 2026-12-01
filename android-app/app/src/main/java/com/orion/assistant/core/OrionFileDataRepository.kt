package com.orion.assistant.core

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * One durable, portable DATA root for ORION memory and knowledge.
 * Records are UTF-8 TSV with Base64URL fields; no Android framework dependency.
 *
 * This is local app-private persistence, not encryption or cross-device sync.
 * Sensitive data must not be stored until the Keystore-backed layer is connected.
 */
class OrionFileDataRepository(dataRoot: File) :
    OrionMemoryRepository,
    OrionKnowledgeRepository {

    private val root = File(dataRoot, "data")
    private val memoryFile = File(File(root, "memory"), "memory.tsv")
    private val knowledgeFile = File(File(root, "knowledge"), "knowledge.tsv")

    init {
        check(memoryFile.parentFile?.mkdirs() != false || memoryFile.parentFile?.isDirectory == true)
        check(knowledgeFile.parentFile?.mkdirs() != false || knowledgeFile.parentFile?.isDirectory == true)
    }

    @Synchronized
    fun remember(title: String, content: String, source: String? = "user"): Boolean =
        append(memoryFile, title, content, source)

    @Synchronized
    fun learn(title: String, content: String, source: String): Boolean =
        append(knowledgeFile, title, content, source)

    @Synchronized
    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
        searchFile(memoryFile, query, limit)

    @Synchronized
    fun searchKnowledge(query: String, limit: Int): List<OrionKnowledgeItem> =
        searchFile(knowledgeFile, query, limit)

    @Synchronized
    override fun search(query: String, limit: Int,): List<OrionKnowledgeItem> =
        searchKnowledge(query, limit)

    @Synchronized
    fun counts(): Pair<Int, Int> =
        read(memoryFile).size to read(knowledgeFile).size

    private fun append(file: File, title: String, content: String, source: String?): Boolean {
        val cleanTitle = title.trim()
        val cleanContent = content.trim()
        if (cleanTitle.isEmpty() || cleanContent.isEmpty()) return false
        val existing = read(file)
        if (existing.any {
            it.title.equals(cleanTitle, true) &&
                it.content.equals(cleanContent, true)
        }) return false

        val fields = listOf(
            UUID.randomUUID().toString(),
            cleanTitle,
            cleanContent,
            source.orEmpty()
        ).joinToString("\t") { encode(it) }
        file.parentFile?.mkdirs()
        file.appendText(fields + "\n", Charsets.UTF_8)
        return true
    }

    private fun searchFile(file: File, query: String, limit: Int): List<OrionKnowledgeItem> {
        if (limit <= 0) return emptyList()
        val terms = tokens(query)
        if (terms.isEmpty()) return emptyList()
        return read(file).mapNotNull { item ->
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
        java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decode(value: String): String =
        String(java.util.Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)
}
