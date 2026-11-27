package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Importeur local : conserve les originaux et indexe les fichiers texte. */
class OrionDocumentEngine(context: Context) {
    private val app = context.applicationContext
    private val directory = OrionStorageLayout(app).documents
    private val index = File(directory, "index.json")
    private val knowledge = OrionKnowledgeEngine(app)
    private val encryptedFiles = OrionEncryptedFileStore(app, "orion.document-index.aes256.v1")
    private val lock = Any()

    data class Document(val name: String, val path: String, val mimeType: String,
        val size: Long, val importedAt: Long, val indexed: Boolean)

    fun import(uri: Uri): Document? = synchronized(lock) {
        // Le document original est traité en mémoire puis son texte extrait est
        // enregistré chiffré par DocumentStore. Aucun original n'est laissé en clair.
        val store = DocumentStore(app)
        val extractedFile = store.importDocument(uri)
        val extractedText = store.read(extractedFile)
        val name = extractedFile.name
        val mime = app.contentResolver.getType(uri) ?: "application/octet-stream"
        val indexed = knowledge.learn(
            extractedFile.nameWithoutExtension.take(160),
            extractedText.take(MAX_INDEXED_CHARS),
            "document:$name"
        )
        val item = Document(
            name = name,
            path = extractedFile.absolutePath,
            mimeType = mime,
            size = extractedFile.length(),
            importedAt = System.currentTimeMillis(),
            indexed = indexed
        )
        writeIndex((documentsUnsafe().filterNot { it.path == item.path } + item).takeLast(MAX_DOCUMENTS))
        item
    }

    fun documents(): List<Document> = synchronized(lock) { documentsUnsafe() }
    fun count(): Int = documents().size

    private fun queryName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun uniqueFile(name: String): File {
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "").takeIf { it.isNotBlank() }?.let { ".$it" } ?: ""
        var candidate = File(directory, name)
        var suffix = 1
        while (candidate.exists()) candidate = File(directory, "${base}_${suffix++}$ext")
        return candidate
    }

    private fun documentsUnsafe(): List<Document> {
        if (!index.isFile) return emptyList()
        val array = JSONArray(encryptedFiles.readText(index))
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Document(o.optString("name"), o.optString("path"), o.optString("mimeType"),
                o.optLong("size"), o.optLong("importedAt"), o.optBoolean("indexed"))
        }
    }

    private fun writeIndex(items: List<Document>) {
        val array = JSONArray()
        items.forEach { d ->
            array.put(JSONObject().put("name", d.name).put("path", d.path)
                .put("mimeType", d.mimeType).put("size", d.size)
                .put("importedAt", d.importedAt).put("indexed", d.indexed))
        }
        encryptedFiles.writeText(index, array.toString())
    }

    companion object {
        private const val MAX_DOCUMENTS = 500
        private const val MAX_TEXT_BYTES = 2L * 1024L * 1024L
        private const val MAX_INDEXED_CHARS = 50_000
    }
}
