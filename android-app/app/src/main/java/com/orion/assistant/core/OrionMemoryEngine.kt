package com.orion.assistant.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mémoire locale ORION. Les données restent hors de l'APK, dans filesDir/ORION_DATA.
 * L'export/import pourra être ajouté sans changer l'API publique de cette classe.
 */
class OrionMemoryEngine(context: Context) {
    private val root = File(context.filesDir, "ORION_DATA").apply { mkdirs() }
    private val memoryDir = File(root, "memory").apply { mkdirs() }
    private val conversationFile = File(memoryDir, "conversation.json")
    private val factsFile = File(memoryDir, "facts.json")
    private val lock = Any()

    data class Message(val role: String, val text: String, val timestamp: Long)
    data class Fact(val key: String, val value: String, val updatedAt: Long)

    fun addMessage(role: String, text: String) = synchronized(lock) {
        if (text.isBlank()) return@synchronized
        val all = readArray(conversationFile)
        all.put(JSONObject().put("role", role).put("text", text).put("timestamp", System.currentTimeMillis()))
        // Conserver un historique local raisonnable ; export complet ajouté ultérieurement.
        val trimmed = JSONArray()
        val start = (all.length() - 500).coerceAtLeast(0)
        for (i in start until all.length()) trimmed.put(all.getJSONObject(i))
        writeAtomic(conversationFile, trimmed.toString())
    }

    fun recentMessages(limit: Int = 50): List<Message> = synchronized(lock) {
        val all = readArray(conversationFile)
        val start = (all.length() - limit.coerceAtLeast(1)).coerceAtLeast(0)
        (start until all.length()).mapNotNull { i ->
            runCatching {
                val o = all.getJSONObject(i)
                Message(o.optString("role"), o.optString("text"), o.optLong("timestamp"))
            }.getOrNull()
        }
    }

    fun remember(key: String, value: String) = synchronized(lock) {
        if (key.isBlank() || value.isBlank()) return@synchronized
        val all = readArray(factsFile)
        val replacement = JSONArray()
        for (i in 0 until all.length()) {
            val o = all.optJSONObject(i) ?: continue
            if (!o.optString("key").equals(key.trim(), true)) replacement.put(o)
        }
        replacement.put(JSONObject().put("key", key.trim()).put("value", value.trim()).put("updatedAt", System.currentTimeMillis()))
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
        val terms = query.lowercase(Locale.ROOT).split(Regex("\\W+")).filter { it.length > 2 }.toSet()
        if (terms.isEmpty()) return emptyList()
        return facts().filter { f ->
            val haystack = (f.key + " " + f.value).lowercase(Locale.ROOT)
            terms.any { it in haystack }
        }.take(8)
    }

    fun storageDirectory(): File = root

    private fun readArray(file: File): JSONArray = runCatching {
        if (file.exists()) JSONArray(file.readText()) else JSONArray()
    }.getOrElse { JSONArray() }

    private fun writeAtomic(file: File, content: String) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(content)
        if (file.exists() && !file.delete()) throw IllegalStateException("Impossible de remplacer ${file.name}")
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }
}
