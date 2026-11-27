package com.orion.assistant.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * Mémoire conversationnelle locale. Les données sont conservées hors APK
 * dans l'espace privé de l'application et séparées des connaissances.
 */
class OrionMemoryEngine(context: Context) {
    private val layout = OrionStorageLayout(context)
    private val root = layout.root
    private val memoryDir = layout.memory
    private val conversationFile = File(memoryDir, "conversation.json")
    private val factsFile = File(memoryDir, "facts.json")
    private val lock = Any()

    data class Message(val role: String, val text: String, val timestamp: Long)
    data class Fact(val key: String, val value: String, val updatedAt: Long)

    fun addMessage(role: String, text: String) = synchronized(lock) {
        if (text.isBlank()) return@synchronized
        val all = readArray(conversationFile)
        all.put(JSONObject().put("role", role).put("text", text.take(20_000))
            .put("timestamp", System.currentTimeMillis()))
        val trimmed = JSONArray()
        val start = (all.length() - MAX_MESSAGES).coerceAtLeast(0)
        for (i in start until all.length()) trimmed.put(all.getJSONObject(i))
        writeAtomic(conversationFile, trimmed.toString())
    }

    fun recentMessages(limit: Int = 50): List<Message> = synchronized(lock) {
        val all = readArray(conversationFile)
        val start = (all.length() - limit.coerceIn(1, MAX_MESSAGES)).coerceAtLeast(0)
        (start until all.length()).mapNotNull { i ->
            runCatching {
                val o = all.getJSONObject(i)
                Message(o.optString("role"), o.optString("text"), o.optLong("timestamp"))
            }.getOrNull()
        }
    }

    fun remember(key: String, value: String) = synchronized(lock) {
        val cleanKey = key.trim().take(160)
        val cleanValue = value.trim().take(20_000)
        if (cleanKey.isBlank() || cleanValue.isBlank()) return@synchronized
        val all = readArray(factsFile)
        val replacement = JSONArray()
        for (i in 0 until all.length()) {
            val o = all.optJSONObject(i) ?: continue
            if (!o.optString("key").equals(cleanKey, true)) replacement.put(o)
        }
        replacement.put(JSONObject().put("key", cleanKey).put("value", cleanValue)
            .put("updatedAt", System.currentTimeMillis()))
        writeAtomic(factsFile, replacement.toString())
    }

    fun facts(): List<Fact> = synchronized(lock) {
        val all = readArray(factsFile)
        (0 until all.length()).mapNotNull { i ->
            runCatching {
                val o = all.getJSONObject(i)
                Fact(o.getString("key"), o.getString("value"), o.optLong("updatedAt"))
            }.getOrNull()
        }
    }

    fun searchFacts(query: String): List<Fact> {
        val terms = normalizeSearch(query)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 2 }.toSet()
        if (terms.isEmpty()) return emptyList()
        return facts().map { fact ->
            val haystack = normalizeSearch(fact.key + " " + fact.value)
            fact to terms.count { it in haystack }
        }.filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(8).map { it.first }
    }

    fun clearConversation() = synchronized(lock) {
        if (conversationFile.exists() && !conversationFile.delete()) {
            throw IllegalStateException("Impossible d'effacer l'historique conversationnel.")
        }
    }

    fun storageDirectory(): File = root

    private fun normalizeSearch(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")

    private fun readArray(file: File): JSONArray = runCatching {
        if (file.isFile) JSONArray(file.readText()) else JSONArray()
    }.getOrElse { JSONArray() }

    private fun writeAtomic(file: File, content: String) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(content)
        val backup = File(file.parentFile, file.name + ".bak")
        if (file.exists()) {
            if (backup.exists()) backup.delete()
            if (!file.renameTo(backup)) {
                temp.delete()
                throw IllegalStateException("Impossible de sauvegarder ${file.name}")
            }
        }
        if (!temp.renameTo(file)) {
            if (backup.exists()) backup.renameTo(file)
            temp.delete()
            throw IllegalStateException("Impossible d'enregistrer ${file.name}")
        }
        if (backup.exists()) backup.delete()
    }

    companion object {
        private const val MAX_MESSAGES = 500
    }
}
