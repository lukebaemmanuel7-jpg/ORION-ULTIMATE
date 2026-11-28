package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.UUID

/** Importeur local : conserve les originaux et indexe les fichiers texte. */
class OrionDocumentEngine(context: Context) {
    private val app = context.applicationContext
    private val directory = OrionStorageLayout(app).documents
    private val index = File(directory, "index.json")
    private val knowledge = OrionKnowledgeEngine(app)
    private val lock = Any()

    data class Document(
        val name: String,
        val path: String,
        val mimeType: String,
        val size: Long,
        val importedAt: Long,
        val indexed: Boolean
    )

    /**
     * Copie bornée et atomique. Un document trop volumineux ou une copie
     * interrompue ne doit jamais laisser un fichier partiel dans la bibliothèque.
     */
    fun import(uri: Uri): Document? = synchronized(lock) {
        val resolver = app.contentResolver
        val name = queryName(uri) ?: "document_${System.currentTimeMillis()}"
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val safeName = name.substringAfterLast('/').replace(
            Regex("[^\\p{L}\\p{N}._-]"), "_"
        ).take(120).ifBlank { "document_${System.currentTimeMillis()}" }

        directory.mkdirs()
        val target = uniqueFile(safeName)
        val temporary = File(directory, ".${UUID.randomUUID()}.importing")

        try {
            val input = resolver.openInputStream(uri) ?: return@synchronized null
            var copied = 0L
            input.use { source ->
                FileOutputStream(temporary).use { sink ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        copied += count
                        if (copied > MAX_DOCUMENT_BYTES) {
                            throw IOException("Document trop volumineux : limite de 20 Mo.")
                        }
                        sink.write(buffer, 0, count)
                    }
                    sink.flush()
                    sink.fd.sync()
                }
            }
            if (copied == 0L) throw IOException("Le document est vide.")
            if (!temporary.renameTo(target)) {
                throw IOException("Impossible de finaliser la copie du document.")
            }

            val textType = mime.startsWith("text/") ||
                target.extension.lowercase(Locale.ROOT) in
                setOf("txt", "md", "csv", "json", "xml", "html")
            var indexed = false
            if (textType && target.length() <= MAX_TEXT_BYTES) {
                val text = runCatching { target.readText(Charsets.UTF_8) }.getOrDefault("")
                if (text.isNotBlank()) {
                    indexed = knowledge.learn(
                        target.nameWithoutExtension.take(160),
                        text.take(MAX_INDEXED_CHARS),
                        "document:${target.name}"
                    )
                }
            }

            val item = Document(
                target.name, target.absolutePath, mime, target.length(),
                System.currentTimeMillis(), indexed
            )
            try {
                writeIndex((documentsUnsafe().filterNot { it.name == item.name } + item)
                    .takeLast(MAX_DOCUMENTS))
            } catch (error: Exception) {
                target.delete()
                throw error
            }
            item
        } catch (_: Exception) {
            temporary.delete()
            target.delete()
            null
        }
    }

    fun documents(): List<Document> = synchronized(lock) { documentsUnsafe() }
    fun count(): Int = documents().size

    private fun queryName(uri: Uri): String? = runCatching {
        app.contentResolver.query(
            uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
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

    private fun documentsUnsafe(): List<Document> = runCatching {
        if (!index.isFile) return@runCatching emptyList()
        val array = JSONArray(index.readText())
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Document(
                o.optString("name"), o.optString("path"), o.optString("mimeType"),
                o.optLong("size"), o.optLong("importedAt"), o.optBoolean("indexed")
            )
        }
    }.getOrDefault(emptyList())

    private fun writeIndex(items: List<Document>) {
        val array = JSONArray()
        items.forEach { d ->
            array.put(
                JSONObject()
                    .put("name", d.name)
                    .put("path", d.path)
                    .put("mimeType", d.mimeType)
                    .put("size", d.size)
                    .put("importedAt", d.importedAt)
                    .put("indexed", d.indexed)
            )
        }
        val temp = File(directory, "index.json.tmp")
        val backup = File(directory, "index.json.bak")
        temp.writeText(array.toString())
        if (index.exists() && !index.renameTo(backup)) {
            temp.delete()
            throw IllegalStateException("Impossible de sauvegarder l'index documentaire.")
        }
        if (!temp.renameTo(index)) {
            if (backup.exists()) backup.renameTo(index)
            temp.delete()
            throw IllegalStateException("Impossible d'enregistrer l'index documentaire.")
        }
        if (backup.exists()) backup.delete()
    }

    companion object {
        private const val MAX_DOCUMENTS = 500
        private const val MAX_DOCUMENT_BYTES = 20L * 1024L * 1024L
        private const val MAX_TEXT_BYTES = 2L * 1024L * 1024L
        private const val MAX_INDEXED_CHARS = 50_000
    }
}
