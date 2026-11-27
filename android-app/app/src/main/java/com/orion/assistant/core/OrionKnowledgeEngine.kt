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

    private fun normalizeSearch(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")

    private fun readEntries(): List<Entry> = runCatching {
        if (!file.isFile) return@runCatching emptyList()
        val array = JSONArray(file.readText())
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            Entry(
                id = item.optString("id"),
                title = item.optString("title"),
                content = item.optString("content"),
                source = item.optString("source", "unknown"),
                createdAt = item.optLong("createdAt")
            ).takeIf { it.title.isNotBlank() && it.content.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    private fun writeEntries(entries: List<Entry>) {
        file.parentFile?.mkdirs()
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("title", entry.title)
                    .put("content", entry.content)
                    .put("source", entry.source)
                    .put("createdAt", entry.createdAt)
            )
        }
        val temp = File(file.parentFile, file.name + ".tmp")
        val backup = File(file.parentFile, file.name + ".bak")
        temp.writeText(array.toString())
        if (file.exists()) {
            if (backup.exists()) backup.delete()
            if (!file.renameTo(backup)) {
                temp.delete()
                throw IllegalStateException("Impossible de sauvegarder la base de connaissances.")
            }
        }
        if (!temp.renameTo(file)) {
            if (backup.exists()) backup.renameTo(file)
            temp.delete()
            throw IllegalStateException("Impossible de finaliser la base de connaissances.")
        }
        if (backup.exists()) backup.delete()
    }

    companion object {
        private const val MAX_ENTRIES = 2_000
    }
}
