package com.orion.assistant.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.security.MessageDigest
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
        const val MAX_EXTRACTED_CHARS = 4_000_000
    }
    data class Passage(val source: String, val text: String, val tokens: List<String>)

    private val directory = File(context.filesDir, "knowledge").apply { mkdirs() }
    private val indexDb: SQLiteDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        context.openOrCreateDatabase("orion_knowledge_index.db", Context.MODE_PRIVATE, null).apply {
            execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS knowledge_passages USING fts4(source, body, tokenize=unicode61)")
            execSQL("CREATE TABLE IF NOT EXISTS knowledge_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        }
    }
    @Volatile private var indexReady = false
    @Volatile private var indexedFingerprint: String? = null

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
        require(extension in setOf("txt", "md", "jsonl", "pdf")) { "Formats acceptés : PDF textuels, TXT, MD et JSONL." }
        if (extension == "pdf") return importPdf(uri, safeName)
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


    /**
     * Conserve le PDF original et crée un index texte local avec les numéros de page.
     * Les PDF image/scannés nécessitent un OCR, non inclus dans cette version.
     */
    private fun importPdf(uri: Uri, safeName: String): File {
        val target = File(directory, safeName)
        val extracted = File(directory, "$safeName.txt")
        val temp = File(directory, "$safeName.importing")
        val textTemp = File(directory, "$safeName.text.importing")
        val pdfBackup = File(directory, "$safeName.previous")
        val textBackup = File(directory, "$safeName.txt.previous")
        temp.delete(); textTemp.delete(); pdfBackup.delete(); textBackup.delete()

        val currentBytes = directory.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        val replacedBytes = (if (target.isFile) target.length() else 0L) +
            (if (extracted.isFile) extracted.length() else 0L)
        val libraryCapacity = (MAX_LIBRARY_BYTES - currentBytes + replacedBytes).coerceAtLeast(0L)
        val diskCapacity = (context.filesDir.usableSpace - MIN_FREE_SPACE_BYTES).coerceAtLeast(0L)
        val maxPdfBytes = minOf(MAX_DOCUMENT_BYTES, libraryCapacity, diskCapacity)
        require(maxPdfBytes > 0L) { "Bibliothèque pleine ou espace libre insuffisant." }

        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("PDF illisible.")
            var copied = 0L
            input.use { src ->
                temp.outputStream().buffered().use { dst ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = src.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        copied += count
                        require(copied <= maxPdfBytes) { "PDF trop volumineux : limite de 20 Mo ou réserve de stockage atteinte." }
                        dst.write(buffer, 0, count)
                    }
                }
            }
            require(copied >= 8L) { "PDF vide ou incomplet." }
            val signature = ByteArray(5)
            temp.inputStream().use { input ->
                var offset = 0
                while (offset < signature.size) {
                    val count = input.read(signature, offset, signature.size - offset)
                    if (count < 0) break
                    offset += count
                }
                require(offset == signature.size) { "En-tête PDF incomplet." }
            }
            require(String(signature, Charsets.US_ASCII) == "%PDF-") { "Signature PDF invalide." }

            PDFBoxResourceLoader.init(context.applicationContext)
            val extractedText = StringBuilder()
            PDDocument.load(temp).use { document ->
                val pages = document.numberOfPages
                require(pages in 1..500) { "PDF trop long : limite de 500 pages par import." }
                val stripper = PDFTextStripper().apply { sortByPosition = true }
                for (page in 1..pages) {
                    stripper.startPage = page
                    stripper.endPage = page
                    val pageText = stripper.getText(document).trim()
                    if (pageText.isNotBlank()) {
                        extractedText.append("[[ORION_PAGE:").append(page).append("]]\n")
                            .append(pageText).append("\n\n")
                    }
                    require(extractedText.length <= MAX_EXTRACTED_CHARS) {
                        "Texte extrait trop volumineux : limite de 4 millions de caractères."
                    }
                }
            }
            require(extractedText.length >= 80) {
                "Aucun texte exploitable trouvé. Ce PDF semble scanné ou composé d'images ; l'OCR n'est pas encore disponible."
            }
            val textBytes = extractedText.toString().toByteArray(Charsets.UTF_8)
            require(currentBytes - replacedBytes + copied + textBytes.size <= MAX_LIBRARY_BYTES) {
                "La bibliothèque dépasserait sa limite de 500 Mo après extraction du PDF."
            }
            require(context.filesDir.usableSpace >= copied + textBytes.size + MIN_FREE_SPACE_BYTES) {
                "Espace libre insuffisant pour conserver le PDF et son index texte."
            }
            textTemp.writeBytes(textBytes)

            val hadPdf = target.exists()
            val hadText = extracted.exists()
            if (hadPdf) require(target.renameTo(pdfBackup)) { "Impossible de protéger l'ancien PDF." }
            if (hadText) require(extracted.renameTo(textBackup)) {
                if (hadPdf) pdfBackup.renameTo(target)
                error("Impossible de protéger l'ancien index texte.")
            }
            try {
                require(temp.renameTo(target)) { "Impossible d'installer le PDF." }
                require(textTemp.renameTo(extracted)) { "Impossible d'installer le texte extrait." }
                pdfBackup.delete()
                textBackup.delete()
            } catch (e: Exception) {
                target.delete()
                extracted.delete()
                if (hadPdf && pdfBackup.exists()) pdfBackup.renameTo(target)
                if (hadText && textBackup.exists()) textBackup.renameTo(extracted)
                throw e
            }
            rebuild()
            return target
        } catch (e: Exception) {
            temp.delete()
            textTemp.delete()
            if (pdfBackup.exists() && !target.exists()) pdfBackup.renameTo(target)
            if (textBackup.exists() && !extracted.exists()) textBackup.renameTo(extracted)
            throw e
        } finally {
            temp.delete()
            textTemp.delete()
        }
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

    fun countSources(): Int = directory.listFiles()?.count { file ->
        file.isFile && !file.name.endsWith(".pdf.txt", true) &&
            file.extension.lowercase() in setOf("txt", "md", "jsonl", "pdf")
    } ?: 0

    /**
     * Index persistant FTS4 sur disque : le corpus complet n'est plus conservé
     * en mémoire vive. Les documents originaux restent dans le dossier privé.
     */
    private fun sourceFingerprint(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val sources = directory.listFiles()?.filter { file ->
            file.isFile && (file.name.endsWith(".pdf.txt", true) ||
                file.extension.lowercase() in setOf("txt", "md", "jsonl"))
        }?.sortedBy { it.name }.orEmpty()
        sources.forEach { file ->
            val entry = file.name + ":" + file.length() + ":" + file.lastModified() + "\n"
            digest.update(entry.toByteArray(Charsets.UTF_8))
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    @Synchronized
    fun rebuild() {
        val db = indexDb
        val fingerprint = sourceFingerprint()
        db.beginTransaction()
        try {
            db.delete("knowledge_passages", null, null)
            val insert = db.compileStatement("INSERT INTO knowledge_passages(source, body) VALUES (?, ?)")
            try {
                directory.listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.forEach { file ->
                    when {
                        file.name.endsWith(".pdf.txt", true) ->
                            indexPdfText(insert, file.name.removeSuffix(".txt"), file.readText(Charsets.UTF_8))
                        file.extension.lowercase() in setOf("txt", "md") ->
                            indexText(insert, file.name, file.readText(Charsets.UTF_8))
                        file.extension.equals("jsonl", true) -> file.forEachLine(Charsets.UTF_8) { line ->
                            val value = runCatching {
                                val obj = JSONObject(line)
                                listOf("text", "content", "body", "passage")
                                    .firstNotNullOfOrNull { key -> obj.optString(key).takeIf(String::isNotBlank) }
                            }.getOrNull() ?: line.takeIf { it.isNotBlank() }
                            if (!value.isNullOrBlank()) indexText(insert, file.name, value)
                        }
                    }
                }
            } finally {
                insert.close()
            }
            db.execSQL("INSERT OR REPLACE INTO knowledge_meta(key, value) VALUES('source_fingerprint', ?)", arrayOf(fingerprint))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        indexedFingerprint = fingerprint
        indexReady = true
    }

    private fun indexPdfText(insert: android.database.sqlite.SQLiteStatement, source: String, raw: String) {
        val marker = Regex("(?m)^\\[\\[ORION_PAGE:(\\d+)]]\\s*$")
        val matches = marker.findAll(raw).toList()
        if (matches.isEmpty()) {
            indexText(insert, source, raw)
            return
        }
        matches.forEachIndexed { index, match ->
            val start = match.range.last + 1
            val end = matches.getOrNull(index + 1)?.range?.first ?: raw.length
            indexText(insert, "$source — page ${match.groupValues[1]}", raw.substring(start, end))
        }
    }

    private fun indexText(insert: android.database.sqlite.SQLiteStatement, source: String, raw: String) {
        // Les entrées FAQ « Q : ... R : ... » sont chacune indexées séparément, même si le fichier ne contient pas de ligne vide entre elles.\n        val separator = Regex("(?m)\\n\\s*\\n|(?=^Q\\s*:)")
        var start = 0
        fun addParagraph(endExclusive: Int) {
            val paragraph = raw.substring(start, endExclusive).trim()
            if (paragraph.length < 30) return
            var offset = 0
            while (offset < paragraph.length) {
                val end = (offset + 700).coerceAtMost(paragraph.length)
                val piece = paragraph.substring(offset, end).trim()
                if (tokenize(piece).isNotEmpty()) {
                    insert.clearBindings()
                    insert.bindString(1, source)
                    insert.bindString(2, piece)
                    insert.executeInsert()
                }
                if (end == paragraph.length) break
                offset = (end - 70).coerceAtLeast(offset + 1)
            }
        }
        separator.findAll(raw).forEach { match ->
            addParagraph(match.range.first)
            start = match.range.last + 1
        }
        addParagraph(raw.length)
    }

    private fun ensureIndexReady() {
        val fingerprint = sourceFingerprint()
        if (indexReady && indexedFingerprint == fingerprint) return
        synchronized(this) {
            if (indexReady && indexedFingerprint == fingerprint) return
            val savedFingerprint = indexDb.rawQuery(
                "SELECT value FROM knowledge_meta WHERE key = 'source_fingerprint'", null
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            if (savedFingerprint == fingerprint) {
                indexedFingerprint = fingerprint
                indexReady = true
            } else {
                rebuild()
            }
        }
    }

    private fun ftsPhrase(term: String): String = "\"" + term.replace("\"", "\"\"") + "\""

    fun retrieve(query: String, limit: Int = 3): List<Passage> {
        ensureIndexReady()
        // Réutilise le planificateur français : les mots-outils ne saturent
        // pas la recherche FTS et les questions personnelles sans sujet sont ignorées.
        val terms = OrionReasoningCore.plan(query).terms.distinct().take(10)
        if (terms.isEmpty()) return emptyList()
        val db = indexDb
        // Quote each term so words such as « OR » are not parsed as FTS operators.
        val matchQuery = terms.joinToString(" OR ") { ftsPhrase(it) }
        val total = db.rawQuery("SELECT count(*) FROM knowledge_passages", null).use {
            if (it.moveToFirst()) it.getInt(0).toDouble() else 0.0
        }
        if (total <= 0.0) return emptyList()
        val documentFrequency = terms.associateWith { term ->
            db.rawQuery("SELECT count(*) FROM knowledge_passages WHERE body MATCH ?", arrayOf(ftsPhrase(term))).use {
                if (it.moveToFirst()) it.getInt(0).toDouble() else 0.0
            }
        }
        val candidates = ArrayList<Passage>()
        db.rawQuery(
            "SELECT source, body FROM knowledge_passages WHERE body MATCH ? LIMIT 400",
            arrayOf(matchQuery)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val source = cursor.getString(0) ?: continue
                val body = cursor.getString(1) ?: continue
                candidates += Passage(source, body, tokenize(body))
            }
        }
        if (candidates.isEmpty()) return emptyList()
        val averageLength = candidates.map { it.tokens.size }.average().coerceAtLeast(1.0)
        val k1 = 1.5
        val b = 0.75
        return candidates.map { passage ->
            val tf = passage.tokens.groupingBy { it }.eachCount()
            var score = 0.0
            terms.forEach { term ->
                val frequency = tf[term] ?: 0
                if (frequency > 0) {
                    val df = documentFrequency[term] ?: 0.0
                    val idf = ln(1.0 + (total - df + 0.5) / (df + 0.5))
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

    private fun tokenize(value: String): List<String> {
        val normalized = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return Regex("[\\p{L}\\p{N}]+").findAll(normalized)
            .map { it.value }.filter { it.length >= 2 }.toList()
    }
}
