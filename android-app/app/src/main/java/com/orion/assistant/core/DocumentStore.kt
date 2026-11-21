package com.orion.assistant.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Xml
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.android.gms.tasks.Tasks
import java.util.zip.ZipInputStream

/** Bibliothèque privée ORION : texte, PDF et DOCX avec limites de taille et d'extraction. */
class DocumentStore(private val context: Context) {
    private val directory = File(context.filesDir, "documents").apply { mkdirs() }
    private val maxInputBytes = 10L * 1024 * 1024
    private val maxExtractedChars = 1_000_000

    fun importDocument(uri: Uri): File {
        val originalName = displayName(uri)
        val nameExtension = originalName.substringAfterLast('.', "").lowercase()
        val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        val extension = when {
            nameExtension in setOf("txt", "md", "csv", "html", "htm", "pdf", "docx", "epub") -> nameExtension
            mime == "application/pdf" -> "pdf"
            mime.contains("wordprocessingml") -> "docx"
            mime == "application/epub+zip" -> "epub"
            mime == "text/html" -> "html"
            mime.startsWith("text/") -> "txt"
            else -> nameExtension
        }
        require(extension in setOf("txt", "md", "csv", "html", "htm", "pdf", "docx", "epub")) {
            "Format non pris en charge. Utilise TXT, MD, CSV, HTML, PDF, DOCX ou EPUB."
        }
        val bytes = context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Lecture du document impossible." }
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= maxInputBytes) { "Document trop volumineux (maximum 10 Mo)." }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
        val extracted = when (extension) {
            "pdf" -> extractPdf(bytes)
            "docx" -> extractDocx(bytes)
            "epub" -> extractEpub(bytes)
            else -> bytes.toString(Charsets.UTF_8)
        }.take(maxExtractedChars).trim()
        require(extracted.isNotBlank()) { "Aucun texte exploitable trouvé dans ce document." }
        val safeBase = originalName.substringBeforeLast('.', originalName)
            .replace(Regex("[^A-Za-z0-9._-]"), "_").take(70).ifBlank { "document" }
        val target = File(directory, "${System.currentTimeMillis()}_${safeBase}.txt")
        target.writeText(extracted, Charsets.UTF_8)
        return target
    }

    private fun displayName(uri: Uri): String {
        var name = "document"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        return name
    }

    private fun extractPdf(bytes: ByteArray): String {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument.load(ByteArrayInputStream(bytes)).use { document ->
            require(!document.isEncrypted) { "PDF protégé par mot de passe : extraction impossible." }
            require(document.numberOfPages <= 100) { "PDF trop long (maximum 100 pages)." }
            val embeddedText = PDFTextStripper().getText(document).take(maxExtractedChars).trim()
            if (embeddedText.isNotBlank()) return embeddedText
        }
        // PDF scanné : OCR local (modèle Latin inclus dans l'application), sans envoi réseau.
        return extractPdfWithOcr(bytes)
    }

    private fun extractPdfWithOcr(bytes: ByteArray): String {
        val temporary = File(context.cacheDir, "orion_ocr_${UUID.randomUUID()}.pdf")
        temporary.writeBytes(bytes)
        try {
            ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    require(renderer.pageCount <= 100) { "PDF trop long (maximum 100 pages)." }
                    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    try {
                        val result = StringBuilder()
                        val pagesToScan = minOf(renderer.pageCount, 10)
                        for (index in 0 until pagesToScan) {
                            renderer.openPage(index).use { page ->
                                val pixels = (page.width.toLong() * page.height.toLong()).coerceAtLeast(1L)
                                val scale = minOf(2.0, kotlin.math.sqrt(3_000_000.0 / pixels))
                                val width = (page.width * scale).toInt().coerceAtLeast(1)
                                val height = (page.height * scale).toInt().coerceAtLeast(1)
                                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                try {
                                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val recognized = Tasks.await(
                                        recognizer.process(InputImage.fromBitmap(bitmap, 0)),
                                        30, TimeUnit.SECONDS
                                    )
                                    if (recognized.text.isNotBlank()) result.append(recognized.text).append('\n')
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                            if (result.length >= maxExtractedChars) break
                        }
                        if (renderer.pageCount > pagesToScan && result.isNotBlank()) {
                            result.append("\n[OCR limité aux 10 premières pages.] ")
                        }
                        return result.toString().take(maxExtractedChars)
                    } finally {
                        recognizer.close()
                    }
                }
            }
        } finally {
            temporary.delete()
        }
    }

    private fun extractEpub(bytes: ByteArray): String {
        val output = StringBuilder()
        var expanded = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entries = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                require(entries <= 2000) { "EPUB contenant trop d'éléments." }
                val name = entry.name.lowercase()
                if (!entry.isDirectory && (name.endsWith(".xhtml") || name.endsWith(".html") || name.endsWith(".htm"))) {
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        expanded += count
                        require(expanded <= 20L * 1024 * 1024) { "EPUB trop volumineux après décompression." }
                        out.write(buffer, 0, count)
                    }
                    val parsed = org.jsoup.Jsoup.parse(out.toString("UTF-8"))
                    parsed.select("script,style,nav").remove()
                    val text = parsed.body()?.text().orEmpty()
                    if (text.isNotBlank()) output.append(text).append('\n')
                } else {
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        expanded += count
                        require(expanded <= 20L * 1024 * 1024) { "EPUB trop volumineux après décompression." }
                    }
                }
                zip.closeEntry()
                if (output.length >= maxExtractedChars) break
            }
        }
        return output.toString().take(maxExtractedChars)
    }

    private fun extractDocx(bytes: ByteArray): String {
        var documentXml: ByteArray? = null
        var expandedTotal = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entryCount = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                require(entryCount <= 1000) { "Archive DOCX contenant trop d'éléments." }
                val isDocument = entry.name == "word/document.xml"
                val out = if (isDocument) ByteArrayOutputStream() else null
                val buffer = ByteArray(8192)
                var entryTotal = 0
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    entryTotal += count
                    expandedTotal += count
                    require(entryTotal <= 5 * 1024 * 1024 && expandedTotal <= 15L * 1024 * 1024) {
                        "Contenu DOCX anormalement volumineux ou archive suspecte."
                    }
                    out?.write(buffer, 0, count)
                }
                if (isDocument) documentXml = out?.toByteArray()
                zip.closeEntry()
            }
        }
        val xml = requireNotNull(documentXml) { "Le fichier DOCX ne contient pas de document Word valide." }
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            setInput(ByteArrayInputStream(xml), "UTF-8")
        }
        val result = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && result.length < maxExtractedChars) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "t" -> result.append(parser.nextText())
                    "p", "br" -> result.append('\n')
                    "tab" -> result.append('\t')
                }
            }
            event = parser.next()
        }
        return result.toString()
    }

    fun list(): List<File> = directory.listFiles()?.filter { it.isFile && it.extension == "txt" }
        ?.sortedByDescending { it.lastModified() } ?: emptyList()

    /** Copie bornée des textes extraits, destinée à une migration explicitement demandée. */
    fun exportAllTextDocuments(maxTotalBytes: Long = 30L * 1024 * 1024): List<Pair<String, String>> {
        var total = 0L
        return list().mapNotNull { file ->
            runCatching {
                val size = file.length()
                if (size < 0 || total + size > maxTotalBytes) return@runCatching null
                val text = file.readText(Charsets.UTF_8)
                total += size
                file.name to text
            }.getOrNull()
        }
    }

    fun read(file: File): String = checkedFile(file).readText(Charsets.UTF_8).take(12000)

    fun search(query: String): List<Pair<File, String>> {
        val terms = query.trim().split(Regex("\\s+")).filter { it.length >= 2 }.take(8)
        if (terms.isEmpty()) return emptyList()
        return list().mapNotNull { file ->
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@mapNotNull null
            val index = terms.map { text.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull()
            if (index == null) null else file to text.substring((index - 350).coerceAtLeast(0), (index + 850).coerceAtMost(text.length))
        }.take(20)
    }

    fun delete(file: File): Boolean = runCatching { checkedFile(file).delete() }.getOrDefault(false)

    private fun checkedFile(file: File): File {
        val canonical = file.canonicalFile
        require(canonical.parentFile == directory.canonicalFile && canonical.extension == "txt") { "Document invalide." }
        return canonical
    }
}
