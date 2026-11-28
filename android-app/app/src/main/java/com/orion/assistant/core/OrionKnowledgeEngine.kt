package com.orion.assistant.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * Base de connaissances locale distincte de la mémoire personnelle.
 * Les éléments sont ajoutés explicitement ; aucune donnée Internet n'est
 * enregistrée automatiquement par ce moteur.
 */
class OrionKnowledgeEngine(context: Context) {
    private val file = File(OrionStorageLayout(context).knowledge, "entries.json")
    private val encryptedFiles = OrionEncryptedFileStore(context, "orion.knowledge.json.aes256.v1")
    private val lock = Any()

    data class Entry(
        val id: String,
        val title: String,
        val content: String,
        val source: String,
        val createdAt: Long
    )

    fun learn(title: String, content: String, source: String = "manual"): Boolean =
        synchronized(lock) {
            val cleanTitle = title.trim().take(160)
            val cleanContent = content.trim().take(20_000)
            if (cleanTitle.isBlank() || cleanContent.isBlank()) return@synchronized false

            val entries = readEntries().filterNot {
                it.title.equals(cleanTitle, ignoreCase = true)
            }.toMutableList()

            entries += Entry(
                id = cleanTitle.lowercase(Locale.ROOT).hashCode().toUInt().toString(16) +
                    "-" + System.currentTimeMillis().toString(),
                title = cleanTitle,
                content = cleanContent,
                source = source.take(300),
                createdAt = System.currentTimeMillis()
            )
            writeEntries(entries.takeLast(MAX_ENTRIES))
            true
        }

    fun search(query: String, limit: Int = 5): List<Entry> {
        val terms = normalizeSearch(query)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .toSet()
        if (terms.isEmpty()) return emptyList()

        return synchronized(lock) {
            readEntries()
                .map { entry ->
                    val title = normalizeSearch(entry.title)
                    val content = normalizeSearch(entry.content)
                    val score = terms.sumOf { term ->
                        (if (term in title) 3 else 0) + (if (term in content) 1 else 0)
                    }
                    entry to score
                }
                .filter { it.second > 0 }
                .sortedWith(compareByDescending<Pair<Entry, Int>> { it.second }
                    .thenByDescending { it.first.createdAt })
                .take(limit.coerceIn(1, 20))
                .map { it.first }
        }
    }

    fun count(): Int = synchronized(lock) { readEntries().size }

    fun exportSnapshot(): String = synchronized(lock) {
        val array = JSONArray()
        readEntries().takeLast(500).forEach { entry ->
            array.put(JSONObject().put("id", entry.id).put("title", entry.title)
                .put("content", entry.content).put("source", entry.source)
                .put("createdAt", entry.createdAt))
        }
        array.toString()
    }

    /** Fusionne les connaissances importées par titre sans vider la base actuelle. */
    fun importSnapshot(snapshot: String): Int = synchronized(lock) {
        val array = JSONArray(snapshot)
        require(array.length() <= MAX_ENTRIES) { "Sauvegarde de connaissances trop volumineuse." }
        val merged = readEntries().associateBy { it.title.lowercase(Locale.ROOT) }.toMutableMap()
        var imported = 0
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val title = item.optString("title").trim().take(160)
            val content = item.optString("content").trim().take(20_000)
            if (title.isBlank() || content.isBlank()) continue
            val entry = Entry(
                id = item.optString("id").ifBlank { title.hashCode().toString() + "-" + System.currentTimeMillis() },
                title = title,
                content = content,
                source = item.optString("source", "backup").take(300),
                createdAt = item.optLong("createdAt", System.currentTimeMillis())
            )
            val key = title.lowercase(Locale.ROOT)
            // Une synchronisation ne remplace jamais silencieusement une entrée locale.
            if (!merged.containsKey(key)) {
                merged[key] = entry
                imported++
            }
        }
        writeEntries(merged.values.sortedBy { it.createdAt }.takeLast(MAX_ENTRIES))
        imported
    }

    private fun normalizeSearch(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")

    private fun readEntries(): List<Entry> {
        if (!file.isFile) return emptyList()
        val array = JSONArray(encryptedFiles.readText(file))
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            Entry(
                id = item.optString("id"),
                title = item.optString("title"),
                content = item.optString("content"),
                source = item.optString("source", "unknown"),
                createdAt = item.optLong("createdAt")
            ).takeIf { it.title.isNotBlank() && it.content.isNotBlank() }
        }
    }

    private fun writeEntries(entries: List<Entry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(JSONObject().put("id", entry.id).put("title", entry.title)
                .put("content", entry.content).put("source", entry.source)
                .put("createdAt", entry.createdAt))
        }
        encryptedFiles.writeText(file, array.toString())
    }

    companion object {
        private const val MAX_ENTRIES = 2_000
    }
}
