package com.orion.assistant.core

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.IOException

sealed interface AndroidDocumentImportResult {
    data class Processed(val uri: Uri, val extraction: OrionDocumentExtraction) : AndroidDocumentImportResult
    data class Rejected(val reason: String) : AndroidDocumentImportResult
}

/**
 * SAF bridge: reads only the URI explicitly selected by the user, with a hard
 * byte cap. It never enumerates folders or scans the device in the background.
 */
class AndroidDocumentImportBridge(
    private val resolver: ContentResolver,
    private val processor: OrionDocumentProcessor,
    private val memory: UniversalMemoryCoordinator,
    private val maxInputBytes: Int = 12 * 1024 * 1024,
    private val clock: () -> Long = System::currentTimeMillis
) {
    init { require(maxInputBytes in 1..64 * 1024 * 1024) }

    fun importSelected(uri: Uri, allowOcr: Boolean = false): AndroidDocumentImportResult {
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        val name = displayName(uri) ?: "document"
        val bytes = try {
            resolver.openInputStream(uri)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) {
                        val single = input.read()
                        if (single < 0) break
                        total++
                        if (total > maxInputBytes) return AndroidDocumentImportResult.Rejected(
                            "Le document dépasse la limite de $maxInputBytes octets."
                        )
                        output.write(single)
                        continue
                    }
                    total += count
                    if (total > maxInputBytes) return AndroidDocumentImportResult.Rejected(
                        "Le document dépasse la limite de $maxInputBytes octets."
                    )
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: return AndroidDocumentImportResult.Rejected("Impossible d'ouvrir le document sélectionné.")
        } catch (_: SecurityException) {
            return AndroidDocumentImportResult.Rejected("Accès au document refusé ou expiré.")
        } catch (_: IOException) {
            return AndroidDocumentImportResult.Rejected("Lecture du document interrompue.")
        }
        return AndroidDocumentImportResult.Processed(
            uri,
            processor.process(OrionDocumentInput(name, mime, bytes), allowOcr)
        )
    }

    /** Saves only chunk IDs selected by the user; unselected chunks are discarded. */
    fun saveSelectedChunks(extraction: OrionDocumentExtraction, selectedChunkIds: Set<String>): Int {
        val sink = OrionDocumentKnowledgeSink { fileName, language, chunk, explicitlySelected ->
            val result = memory.remember(
                MemoryWriteRequest(
                    domain = MemoryDomain.DOCUMENT,
                    category = "document_chunk",
                    subject = "$fileName — extrait ${chunk.index + 1}",
                    content = chunk.text,
                    source = "orion://document/${chunk.fingerprint}",
                    tags = setOf("document", "imported", language.name.lowercase()),
                    importance = 60,
                    explicitlyRequested = explicitlySelected,
                    nowEpochMillis = clock().coerceAtLeast(0L)
                )
            )
            result is MemoryWriteResult.Stored
        }
        return OrionDocumentKnowledgeCoordinator(sink).acquire(extraction, selectedChunkIds)
    }

    private fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else null
        }
    }.getOrNull()
}
