package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import kotlin.math.ln

/**
 * Lightweight offline BM25 index inspired by Jarvis Android.
 * Supports user-selected TXT, Markdown and JSONL files in private app storage.
 */
class LocalKnowledgeBase(private val context: Context) {
    private companion object {
        const val MAX_DOCUMENT_BYTES = 20L * 1024 * 1024
        const val MAX_LIBRARY_BYTES = 500L * 1024 * 1024
        const val MIN_FREE_SPACE_BYTES = 100L * 1024 * 1024
    }
    data class Passage(val source: String, val text: String, val tokens: List<String>)

    private val directory = File(context.filesDir, "knowledge").apply { mkdirs() }
    private var passages: List<Passage> = emptyList()
    private var documentFrequency: Map<String, Int> = emptyMap()
    private var averageLength = 1.0

    init {
        installBundledDocuments()
    }

    /**
     * Installe les connaissances générales livrées avec l'APK une seule fois.
     * Les fichiers importés par l'utilisateur restent dans le même index local.
     */
    private fun installBundledDocuments() {
        val names = context.assets.list("knowledge").orEmpty()
        names.filter { it.endsWith(".md", ignoreCase = true) || it.endsWith(".txt", ignoreCase = true) }
            .forEach { name ->
                val target = File(directory, name)
                if (!target.exists()) {
                    runCatching {
                        context.assets.open("knowledge/$name").use { input ->
                            target.outputStream().buffered().use { output -> input.copyTo(output) }
                        }
                    }.onFailure { target.delete() }
                }
            }
    }

    fun import(uri: Uri): File {
        var displayName = "knowledge.txt"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) displayName = it.getString(0) ?: displayName
        }
        val safeName = displayName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^\\p{L}\\p{N}._-]"), "_").take(80)
        val extension = safeName.substringAfterLast('.', "").lowercase()
        require(extension in setOf("txt", "md", "jsonl")) { "Formats acceptés : TXT, MD et JSONL." }
        val target = File(directory, safeName)
        val temp = File(directory, safeName + ".importing")
        val backup = File(directory, safeName + ".previous")
        temp.delete()
        backup.delete()

        // Limites cumulées : un grand nombre de petits imports ne doit pas remplir
        // le stockage privé ni dépasser le quota global de la bibliothèque.
        val currentBytes = directory.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        val replacedBytes = if (target.isFile) target.length() else 0L
        val libraryCapacity = (MAX_LIBRARY_BYTES - currentBytes + replacedBytes).coerceAtLeast(0L)
        val diskCapacity = (context.filesDir.usableSpace - MIN_FREE_SPACE_BYTES).coerceAtLeast(0L)
        val maxAllowed = minOf(MAX_DOCUMENT_BYTES, libraryCapacity, diskCapacity)
        require(maxAllowed > 0L) {
            "Bibliothèque pleine ou espace libre insuffisant. La limite totale est de 500 Mo et ORION conserve 100 Mo libres."
        }

        val input = context.contentResolver.openInputStream(uri) ?: error("Document illisible.")
        try {
            var total = 0L
            input.use { src ->
                temp.outputStream().buffered().use { dst ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = src.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        total += count
                        require(total <= maxAllowed) {
                            "Import interrompu : limite de 20 Mo par document, quota global de 500 Mo ou réserve de 100 Mo atteinte."
                        }
                        dst.write(buffer, 0, count)
                    }
                }
            }
            require(total > 0L) { "Le document est vide." }
            if (target.exists()) require(target.renameTo(backup)) { "Impossible de protéger l'ancien document." }
            if (!temp.renameTo(target)) {
                if (backup.exists()) backup.renameTo(target)
                error("Impossible d'enregistrer le document importé.")
            }
            backup.delete()
        } catch (e: Exception) {
            temp.delete()
            if (backup.exists() && !target.exists()) backup.renameTo(target)
            throw e
        }
        rebuild()
        return target
    }

    /** Enregistre une page web capturée pour la recherche hors connexion. */
    fun saveWebPage(url: String, title: String, content: String): File {
        val cleanTitle = title.replace(Regex("[\\r\\n]+"), " ").trim().take(180).ifBlank { "Page web" }
        val cleanContent = content.trim().take(500_000)
        require(cleanContent.length >= 80) { "La page ne contient pas assez de texte exploitable." }
        val markdown = "# $cleanTitle\n\nSource : $url\n\n$cleanContent"
        val bytes = markdown.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_DOCUMENT_BYTES) { "La page dépasse la limite de 20 Mo par document." }
        val currentBytes = directory.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        require(currentBytes + bytes.size <= MAX_LIBRARY_BYTES) {
            "La bibliothèque ORION a atteint sa limite de 500 Mo. Supprime des documents inutiles avant d'enregistrer cette page."
        }
        require(context.filesDir.usableSpace >= bytes.size + MIN_FREE_SPACE_BYTES) {
            "Espace libre insuffisant : ORION conserve une réserve de 100 Mo pour le fonctionnement du téléphone."
        }
        val target = File(directory, "web_${System.currentTimeMillis()}.md")
        val temp = File(directory, target.name + ".importing")
        try {
            temp.writeBytes(bytes)
            require(temp.renameTo(target)) { "Impossible de finaliser l'enregistrement de la page." }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
        rebuild()
        return target
    }

    fun countSources(): Int = directory.listFiles()?.count { it.isFile && it.extension.lowercase() in setOf("txt", "md", "jsonl") } ?: 0

    fun rebuild() {
        val loaded = ArrayList<Passage>()
        directory.listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.forEach { file ->
            when (file.extension.lowercase()) {
                "txt", "md" -> file.readText(Charsets.UTF_8).let { loaded += splitIntoPassages(file.name, it) }
                "jsonl" -> file.forEachLine(Charsets.UTF_8) { line ->
                    val value = runCatching {
                        val obj = JSONObject(line)
                        listOf("text", "content", "body", "passage")
                            .firstNotNullOfOrNull { key -> obj.optString(key).takeIf(String::isNotBlank) }
                    }.getOrNull() ?: line.takeIf { it.isNotBlank() }
                    if (!value.isNullOrBlank()) loaded += splitIntoPassages(file.name, value)
                }
            }
        }
        passages = loaded
        val df = HashMap<String, Int>()
        passages.forEach { passage -> passage.tokens.toSet().forEach { term -> df[term] = (df[term] ?: 0) + 1 } }
        documentFrequency = df
        averageLength = passages.map { it.tokens.size }.average().takeIf { it.isFinite() && it > 0 } ?: 1.0
    }

    fun retrieve(query: String, limit: Int = 3): List<Passage> {
        if (passages.isEmpty()) rebuild()
        val terms = tokenize(query).distinct()
        if (terms.isEmpty()) return emptyList()
        val n = passages.size.toDouble()
        val k1 = 1.5
        val b = 0.75
        return passages.map { passage ->
            val tf = passage.tokens.groupingBy { it }.eachCount()
            var score = 0.0
            terms.forEach { term ->
                val frequency = tf[term] ?: 0
                if (frequency > 0) {
                    val df = (documentFrequency[term] ?: 0).toDouble()
                    val idf = ln(1.0 + (n - df + 0.5) / (df + 0.5))
                    val denominator = frequency + k1 * (1.0 - b + b * passage.tokens.size / averageLength)
                    score += idf * frequency * (k1 + 1.0) / denominator
                }
            }
            passage to score
        }.filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit.coerceIn(1, 5))
            .map { it.first }
    }

    private fun splitIntoPassages(source: String, raw: String): List<Passage> {
        val out = ArrayList<Passage>()
        raw.split(Regex("\\n\\s*\\n")).map(String::trim).filter { it.length >= 30 }.forEach { paragraph ->
            var start = 0
            while (start < paragraph.length) {
                val end = (start + 700).coerceAtMost(paragraph.length)
                val piece = paragraph.substring(start, end).trim()
                val terms = tokenize(piece)
                if (terms.isNotEmpty()) out += Passage(source, piece, terms)
                if (end == paragraph.length) break
                start = (end - 70).coerceAtLeast(start + 1)
            }
        }
        return out
    }

    private fun tokenize(value: String): List<String> {
        val normalized = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return Regex("[\\p{L}\\p{N}]+").findAll(normalized)
            .map { it.value }.filter { it.length >= 2 }.toList()
    }
}
