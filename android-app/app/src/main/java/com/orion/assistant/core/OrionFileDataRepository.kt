package com.orion.assistant.core

import java.io.File

/**
 * Legacy API compatibility shim.
 *
 * This class intentionally has no plaintext persistence implementation.
 * Android production code may use [dataDirectory] only to locate encrypted
 * journals and legacy migration inputs. All reads/writes through this legacy
 * API fail closed; use AndroidEncryptedOrionDataRepository and
 * AndroidEncryptedOrionMemoryRepository instead.
 *
 * Historical TSV/Base64 files are read only by those encrypted repositories'
 * one-time migration routines, which encrypt, read back, verify, and preserve
 * an encrypted recovery copy before retiring the plaintext source.
 */
@Deprecated("Plaintext persistence is disabled; use Keystore-backed repositories.")
class OrionFileDataStore(dataRoot: File) {
    val dataDirectory: File = File(dataRoot, "data")

    /** No plaintext repository is exposed. */
    val memoryRepository: OrionMemoryRepository = DisabledRepository
    val knowledgeRepository: OrionKnowledgeRepository = DisabledRepository

    /** Legacy write API is deliberately disabled. */
    fun remember(title: String, content: String, source: String? = "user"): Boolean = false

    /** Legacy write API is deliberately disabled. */
    fun learn(title: String, content: String, source: String): Boolean = false

    /** Plaintext legacy files are never read through this compatibility API. */
    fun counts(): Pair<Int, Int> = 0 to 0

    fun listMemory(limit: Int = 100): List<OrionKnowledgeItem> = emptyList()

    fun listKnowledge(limit: Int = 100): List<OrionKnowledgeItem> = emptyList()

    fun loadConversationHistory(limit: Int = 200): List<String> = emptyList()

    /** Legacy plaintext history writes are disabled. */
    fun saveConversationHistory(entries: List<String>, limit: Int = 200): Boolean = false

    fun clearConversationHistory(): Boolean = false

    fun clearMemory(): Boolean = false

    fun clearKnowledge(): Boolean = false

    private object DisabledRepository : OrionMemoryRepository, OrionKnowledgeRepository {
        override fun search(query: String, limit: Int): List<OrionKnowledgeItem> = emptyList()
        override fun save(item: OrionKnowledgeItem): Boolean = false
    }
}
