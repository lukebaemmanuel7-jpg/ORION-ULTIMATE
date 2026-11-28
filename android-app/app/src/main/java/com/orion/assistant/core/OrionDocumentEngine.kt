package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Document as XmlDocument
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Bibliothèque documentaire locale.
 *
 * Les originaux restent conservés séparément de l'index de recherche.
 * Le moteur ne transforme pas un document entier en connaissance manuelle :
 * les passages documentaires ont leur propre index et leur propre cycle de vie.
 */
class OrionDocumentEngine(context: Context) {
    private val app = context.applicationContext
    private val directory = OrionStorageLayout(app).documents
    private val originals = File(directory, "originaux")
    private val index = File(directory, "index.json")
    private val passagesFile = File(directory, "passages.json")
    private val lock = Any()

    data class Document(
        val name: String,
        val path: String,
        val mimeType: String,
        val size: Long,
        val importedAt: Long,
        val indexed: Boolean
    )

    data class SearchResult(
        val documentName: String,
        val passage: String,
        val score: Int,
        val importedAt: Long
    )

    /**
     * Importe un fichier depuis le Storage Access Framework.
     * La taille est bornée avant copie et l'index n'est écrit qu'après extraction.
     */
    fun import(uri: Uri): Document? = synchronized(lock) {
        val resolver = app.contentResolver
        val name = queryName(uri) ?: "document_${System.currentTimeMillis()}"
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val safeName = sanitizeName(name)
        if (querySize(uri) > MAX_DOCUMENT_BYTES) return null
        val input = resolver.openInputStream(uri) ?: return null

        if (!originals.exists() && !originals.mkdirs()) return null
        val target = uniqueFile(safeName)
        val temp = File(originals, target.name + ".importing")
        var committed = false
        var previousDocs: List<Document>? = null
        var previousPassages: List<JSONObject>? = null
        try {
            input.use { source ->
                temp.outputStream().buffered().use { sink ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_DOCUMENT_BYTES) { "Document trop volumineux." }
                        sink.write(buffer, 0, count)
                    }
                }
            }
            require(temp.length() > 0L) { "Le document est vide." }
            require(temp.renameTo(target)) { "Impossible de conserver l'original." }
            committed = true

            val extracted = extractText(target, mime)
            val chunks = if (extracted.isNullOrBlank()) emptyList() else splitIntoPassages(extracted)
            val item = Document(
                target.name, target.absolutePath, mime, target.length(),
                System.currentTimeMillis(), chunks.isNotEmpty()
            )

            val oldDocs = documentsUnsafe()
            val oldPassages = readPassages()
            previousDocs = oldDocs
            previousPassages = oldPassages
            val docs = oldDocs.filterNot { it.path == item.path } + item
            val passageRows = oldPassages.filterNot { it.optString("path") == item.path }.toMutableList()
            chunks.forEachIndexed { i, chunk ->
                passageRows.add(
                    JSONObject().put("name", item.name).put("path", item.path)
                        .put("passage", i + 1).put("content", chunk)
                        .put("importedAt", item.importedAt)
                )
            }

            writePassages(passageRows.takeLast(MAX_PASSAGES))
            writeIndex(docs.takeLast(MAX_DOCUMENTS))
            item
        } catch (_: Exception) {
            // Restore both indexes if the second atomic write fails.
            previousPassages?.let { rows -> runCatching { writePassages(rows) } }
            previousDocs?.let { rows -> runCatching { writeIndex(rows) } }
            if (committed) target.delete()
            null
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    fun documents(): List<Document> = synchronized(lock) { documentsUnsafe() }

    fun count(): Int = documents().size

    /** Recherche locale par mots entiers, sans renvoyer les documents non indexés. */
    fun search(query: String, limit: Int = 5): List<SearchResult> {
        val terms = normalize(query).split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }.toSet()
        if (terms.isEmpty()) return emptyList()
        val safeLimit = limit.coerceIn(1, 20)
        return synchronized(lock) {
            readPassages().mapNotNull { row ->
                val body = row.optString("content")
                val normalized = normalize(body)
                val score = terms.sumOf { term ->
                    Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(term) + "(?![\\p{L}\\p{N}])")
                        .findAll(normalized).count()
                }
                if (score == 0) null else SearchResult(
                    row.optString("name"), body, score, row.optLong("importedAt")
                )
            }.sortedWith(compareByDescending<SearchResult> { it.score }
                .thenByDescending { it.importedAt }).take(safeLimit)
        }
    }

    fun delete(path: String): Boolean = synchronized(lock) {
        val item = documentsUnsafe().firstOrNull { it.path == path } ?: return@synchronized false
        val file = File(item.path)
        if (file.exists() && !file.delete()) return@synchronized false
        writeIndex(documentsUnsafe().filterNot { it.path == path })
        writePassages(readPassages().filterNot { it.optString("path") == path })
        true
    }

    private fun extractText(file: File, mime: String): String? {
        return when (file.extension.lowercase(Locale.ROOT)) {
            "txt", "md", "csv", "json", "xml" ->
                file.inputStream().bufferedReader(Charsets.UTF_8).use { it.readText() }
            "html", "htm" -> {
                val html = file.readText(Charsets.UTF_8)
                    .replace(Regex("(?is)<(script|style|noscript)\\b[^>]*>.*?</\\1>"), " ")
                Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString()
            }
            "docx" -> extractDocx(file)
            // Android n'inclut pas de moteur d'extraction PDF natif.
            // Ne pas prétendre indexer un PDF tant que PDFBox n'est pas intégré.
            "pdf" -> null
            else -> if (mime.startsWith("text/")) file.readText(Charsets.UTF_8) else null
        }?.take(MAX_INDEXED_CHARS)
    }

    private fun extractDocx(file: File): String {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry("word/document.xml") ?: return ""
            zip.getInputStream(entry).use { stream ->
                val factory = DocumentBuilderFactory.newInstance()
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
                factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
                val xml: XmlDocument = factory.newDocumentBuilder().parse(stream)
                val nodes = xml.getElementsByTagName("w:t")
                return (0 until nodes.length).mapNotNull { nodes.item(it)?.textContent }
                    .joinToString(" ").take(MAX_INDEXED_CHARS)
            }
        }
    }

    private fun splitIntoPassages(text: String): List<String> {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        return clean.chunked(PASSAGE_CHARS).map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun sanitizeName(value: String): String =
        value.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^\\p{L}\\p{N}._-]"), "_").take(120)
            .ifBlank { "document_${System.currentTimeMillis()}" }

    private fun queryName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun querySize(uri: Uri): Long = runCatching {
        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE),
            null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else -1L
        } ?: -1L
    }.getOrDefault(-1L)

    private fun uniqueFile(name: String): File {
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "").takeIf { it.isNotBlank() }?.let { ".$it" } ?: ""
        var candidate = File(originals, name)
        var suffix = 1
        while (candidate.exists()) candidate = File(originals, "${base}_${suffix++}$ext")
        return candidate
    }

    private fun documentsUnsafe(): List<Document> = runCatching {
        if (!index.isFile) return@runCatching emptyList()
        val array = JSONArray(index.readText())
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Document(o.optString("name"), o.optString("path"), o.optString("mimeType"),
                o.optLong("size"), o.optLong("importedAt"), o.optBoolean("indexed"))
        }
    }.getOrDefault(emptyList())

    private fun readPassages(): MutableList<JSONObject> = runCatching {
        if (!passagesFile.isFile) return@runCatching mutableListOf()
        val array = JSONArray(passagesFile.readText())
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }.toMutableList()
    }.getOrDefault(mutableListOf())

    private fun writePassages(items: List<JSONObject>) {
        writeAtomic(passagesFile, JSONArray().apply { items.forEach(::put) }.toString())
    }

    private fun writeIndex(items: List<Document>) {
        val array = JSONArray()
        items.forEach { d -> array.put(JSONObject().put("name", d.name).put("path", d.path)
            .put("mimeType", d.mimeType).put("size", d.size).put("importedAt", d.importedAt)
            .put("indexed", d.indexed)) }
        writeAtomic(index, array.toString())
    }

    private fun writeAtomic(destination: File, content: String) {
        val temp = File(destination.parentFile, destination.name + ".tmp")
        val backup = File(destination.parentFile, destination.name + ".bak")
        temp.writeText(content)
        if (destination.exists()) {
            if (backup.exists()) backup.delete()
            check(destination.renameTo(backup)) { "Impossible de sauvegarder ${destination.name}." }
        }
        if (!temp.renameTo(destination)) {
            if (backup.exists()) backup.renameTo(destination)
            throw IllegalStateException("Impossible d'enregistrer ${destination.name}.")
        }
        if (backup.exists()) backup.delete()
    }

    private fun normalize(value: String): String = java.text.Normalizer.normalize(
        value.lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD
    ).replace(Regex("\\p{Mn}+"), "")

    companion object {
        private const val MAX_DOCUMENTS = 500
        private const val MAX_PASSAGES = 10_000
        private const val MAX_DOCUMENT_BYTES = 20L * 1024L * 1024L
        private const val MAX_INDEXED_CHARS = 200_000
        private const val PASSAGE_CHARS = 1_200
        private val STOP_WORDS = setOf("le", "la", "les", "un", "une", "des", "de", "du",
            "et", "ou", "dans", "sur", "pour", "avec", "est", "sont", "que", "qui",
            "comment", "pourquoi", "quoi", "quel", "quelle", "quels", "quelles", "moi")
    }
}
