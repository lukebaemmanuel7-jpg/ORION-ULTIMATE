package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipInputStream

enum class OrionDocumentFormat { TXT, MARKDOWN, HTML, CSV, JSON, DOCX, ODT, PDF, UNKNOWN }
enum class OrionDocumentLanguage { FRENCH, ENGLISH, MIXED, UNKNOWN }
enum class DocumentExtractionStatus { EXTRACTED, EMPTY, UNSUPPORTED, LIMIT_EXCEEDED, INVALID_ENCODING, EXTRACTION_FAILED }

data class OrionDocumentInput(
    val fileName: String,
    val mimeType: String?,
    val bytes: ByteArray,
    val modifiedAtEpochMillis: Long? = null
)

data class OrionDocumentChunk(
    val id: String,
    val index: Int,
    val text: String,
    val fingerprint: String
)

data class OrionDocumentExtraction(
    val status: DocumentExtractionStatus,
    val fileName: String,
    val format: OrionDocumentFormat,
    val language: OrionDocumentLanguage,
    val text: String,
    val chunks: List<OrionDocumentChunk>,
    val warnings: List<String>
)

fun interface OrionPdfTextExtractor {
    fun extract(pdfBytes: ByteArray, maxCharacters: Int): String
}

fun interface OrionOcrExtractor {
    fun extract(input: OrionDocumentInput, maxCharacters: Int): String
}

/**
 * Bounded document ingestion. PDF and OCR engines are injected by platform
 * adapters (for example Android PdfRenderer/ML Kit); the core never silently
 * downloads a model or executes a document.
 */
class OrionDocumentProcessor(
    private val pdfExtractor: OrionPdfTextExtractor? = null,
    private val ocrExtractor: OrionOcrExtractor? = null,
    private val maxInputBytes: Int = 12 * 1024 * 1024,
    private val maxCharacters: Int = 500_000,
    private val chunkCharacters: Int = 2_400,
    private val chunkOverlap: Int = 180
) {
    init {
        require(maxInputBytes in 1..64 * 1024 * 1024)
        require(maxCharacters in 1..2_000_000)
        require(chunkCharacters in 256..8_000)
        require(chunkOverlap in 0 until chunkCharacters)
    }

    fun process(input: OrionDocumentInput, allowOcr: Boolean = false): OrionDocumentExtraction {
        val safeName = sanitizeFileName(input.fileName)
        val format = detectFormat(safeName, input.mimeType)
        if (input.bytes.size > maxInputBytes) return result(DocumentExtractionStatus.LIMIT_EXCEEDED, safeName, format, "")
        if (input.bytes.isEmpty()) return result(DocumentExtractionStatus.EMPTY, safeName, format, "")
        val extracted = try {
            when (format) {
                OrionDocumentFormat.TXT, OrionDocumentFormat.MARKDOWN, OrionDocumentFormat.CSV, OrionDocumentFormat.JSON ->
                    decodeUtf8(input.bytes)
                OrionDocumentFormat.HTML -> stripHtml(decodeUtf8(input.bytes))
                OrionDocumentFormat.DOCX, OrionDocumentFormat.ODT -> extractOfficeText(input.bytes, format)
                OrionDocumentFormat.PDF -> pdfExtractor?.extract(input.bytes, maxCharacters)
                    ?: return result(DocumentExtractionStatus.UNSUPPORTED, safeName, format, "",
                        listOf("Aucun extracteur PDF de plateforme n'est configuré."))
                OrionDocumentFormat.UNKNOWN -> return result(DocumentExtractionStatus.UNSUPPORTED, safeName, format, "")
            }
        } catch (_: CharacterCodingException) {
            return result(DocumentExtractionStatus.INVALID_ENCODING, safeName, format, "")
        } catch (_: Exception) {
            return result(DocumentExtractionStatus.EXTRACTION_FAILED, safeName, format, "")
        }
        var clean = normalizeText(extracted)
        val warnings = mutableListOf<String>()
        // Snapshot the optional collaborator before the branch so Kotlin can safely smart-cast it.
        val configuredOcr = ocrExtractor
        if (clean.isBlank() && allowOcr && configuredOcr != null) {
            clean = runCatching { normalizeText(configuredOcr.extract(input, maxCharacters)) }.getOrElse {
                warnings += "L'extraction OCR a échoué."
                ""
            }
        } else if (clean.isBlank() && format == OrionDocumentFormat.PDF) {
            warnings += "PDF sans texte détectable; l'OCR nécessite une autorisation et un adaptateur."
        }
        if (clean.length > maxCharacters) {
            clean = clean.take(maxCharacters)
            warnings += "Le texte a été tronqué à la limite configurée."
        }
        if (clean.isBlank()) return result(DocumentExtractionStatus.EMPTY, safeName, format, "", warnings)
        val language = detectLanguage(clean)
        return OrionDocumentExtraction(
            DocumentExtractionStatus.EXTRACTED, safeName, format, language, clean,
            chunk(clean), warnings
        )
    }

    private fun result(
        status: DocumentExtractionStatus, name: String, format: OrionDocumentFormat,
        text: String, warnings: List<String> = emptyList()
    ) = OrionDocumentExtraction(status, name, format, OrionDocumentLanguage.UNKNOWN, text, emptyList(), warnings)

    private fun detectFormat(name: String, mime: String?): OrionDocumentFormat {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            ext == "pdf" || mime.equals("application/pdf", true) -> OrionDocumentFormat.PDF
            ext in setOf("txt", "log") || mime.equals("text/plain", true) -> OrionDocumentFormat.TXT
            ext in setOf("md", "markdown") -> OrionDocumentFormat.MARKDOWN
            ext in setOf("html", "htm") || mime.equals("text/html", true) -> OrionDocumentFormat.HTML
            ext == "csv" || mime.equals("text/csv", true) -> OrionDocumentFormat.CSV
            ext == "json" || mime.equals("application/json", true) -> OrionDocumentFormat.JSON
            ext == "docx" || mime.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", true) -> OrionDocumentFormat.DOCX
            ext == "odt" || mime.equals("application/vnd.oasis.opendocument.text", true) -> OrionDocumentFormat.ODT
            else -> OrionDocumentFormat.UNKNOWN
        }
    }

    /**
     * Reads only known text XML entries from office ZIP containers. No entry is
     * extracted to disk; macro projects, relationships and embedded objects are ignored.
     */
    private fun extractOfficeText(bytes: ByteArray, format: OrionDocumentFormat): String {
        val allowed = if (format == OrionDocumentFormat.DOCX) {
            Regex("word/(document|header[0-9]*|footer[0-9]*)\\.xml")
        } else Regex("content\\.xml")
        val seen = HashSet<String>()
        val output = StringBuilder()
        var entries = 0
        var expanded = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                if (entries > 256) throw IllegalArgumentException("Too many office archive entries.")
                val capture = !entry.isDirectory && allowed.matches(entry.name)
                if (capture && !seen.add(entry.name)) {
                    throw IllegalArgumentException("Duplicate office XML entry.")
                }
                val buffer = if (capture) ByteArrayOutputStream() else null
                val chunk = ByteArray(8 * 1024)
                var entryBytes = 0
                while (true) {
                    val count = zip.read(chunk)
                    if (count < 0) break
                    entryBytes += count
                    expanded += count
                    // Count skipped media and metadata too: closeEntry() alone can
                    // inflate an unbounded ZIP member while advancing to the next.
                    if (entryBytes > 4 * 1024 * 1024 || expanded > 8 * 1024 * 1024) {
                        throw IllegalArgumentException("Office archive expansion limit exceeded.")
                    }
                    buffer?.write(chunk, 0, count)
                }
                if (buffer != null) {
                    val xml = decodeUtf8(buffer.toByteArray())
                    val plain = xml.replace(Regex("<[^>]{1,2048}>"), " ")
                        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                        .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
                    output.append(plain).append('\n')
                }
                zip.closeEntry()
            }
        }
        if (seen.isEmpty()) throw IllegalArgumentException("No supported office text part found.")
        return output.toString()
    }

    private fun decodeUtf8(bytes: ByteArray): String {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return decoder.decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    }

    private fun stripHtml(value: String): String {
        val withoutActive = value.replace(Regex("(?is)<(script|style|noscript|iframe)[^>]*>.*?</\\1>"), " ")
        val withoutTags = withoutActive.replace(Regex("(?s)<[^>]{0,4096}>"), " ")
        return withoutTags.replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&#39;", "'")
    }

    private fun normalizeText(value: String): String = value
        .replace("\r\n", "\n").replace('\r', '\n')
        .map { ch -> if (ch == '\n' || ch == '\t' || !ch.isISOControl()) ch else ' ' }
        .joinToString("")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    private fun chunk(text: String): List<OrionDocumentChunk> {
        val chunks = mutableListOf<OrionDocumentChunk>()
        var start = 0
        while (start < text.length) {
            var end = minOf(text.length, start + chunkCharacters)
            if (end < text.length) {
                val boundary = text.lastIndexOfAny(charArrayOf('\n', '.', '!', '?', ' '), end)
                if (boundary > start + chunkCharacters / 2) end = boundary + 1
            }
            val part = text.substring(start, end).trim()
            if (part.isNotEmpty()) {
                val hash = sha256(part)
                val index = chunks.size
                // Keep content identity stable but distinguish repeated occurrences.
                val occurrenceId = sha256("${index}:${hash}").take(32)
                chunks += OrionDocumentChunk(occurrenceId, index, part, hash)
            }
            if (end >= text.length) break
            start = (end - chunkOverlap).coerceAtLeast(start + 1)
        }
        return chunks
    }

    private fun detectLanguage(text: String): OrionDocumentLanguage {
        val words = normalize(text).split(Regex("[^a-z]+")).filter { it.length > 1 }
        val fr = words.count { it in FRENCH_MARKERS }
        val en = words.count { it in ENGLISH_MARKERS }
        return when {
            fr == 0 && en == 0 -> OrionDocumentLanguage.UNKNOWN
            fr > 0 && en > 0 && minOf(fr, en) * 3 >= maxOf(fr, en) -> OrionDocumentLanguage.MIXED
            fr > en -> OrionDocumentLanguage.FRENCH
            else -> OrionDocumentLanguage.ENGLISH
        }
    }

    private fun normalize(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

    private fun sanitizeFileName(value: String): String {
        val base = value.replace('\\', '/').substringAfterLast('/').trim()
            .replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(120)
        return base.ifBlank { "document" }
    }

    private fun sha256(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private companion object {
        val FRENCH_MARKERS = setOf("le", "la", "les", "des", "une", "est", "dans", "pour", "avec", "qui", "que", "sur", "et", "du", "ce")
        val ENGLISH_MARKERS = setOf("the", "and", "is", "are", "in", "for", "with", "that", "this", "from", "you", "of", "to", "on")
    }
}


fun interface OrionDocumentKnowledgeSink {
    fun rememberChunk(fileName: String, language: OrionDocumentLanguage, chunk: OrionDocumentChunk,
                      explicitlySelected: Boolean): Boolean
}

/** Persists only individually selected chunks; a whole-document auto-save is never implied. */
class OrionDocumentKnowledgeCoordinator(
    private val sink: OrionDocumentKnowledgeSink,
    private val maxChunks: Int = 100
) {
    init { require(maxChunks in 1..500) }

    fun acquire(document: OrionDocumentExtraction, selectedChunkIds: Set<String>): Int {
        if (document.status != DocumentExtractionStatus.EXTRACTED) return 0
        val selected = selectedChunkIds.take(maxChunks).toSet()
        var saved = 0
        document.chunks.take(maxChunks).forEach { chunk ->
            if (chunk.id in selected) {
                if (runCatching { sink.rememberChunk(document.fileName, document.language, chunk, true) }.getOrDefault(false)) {
                    saved++
                }
            }
        }
        return saved
    }
}

enum class TranslationLanguage(val code: String) { FRENCH("fr"), ENGLISH("en") }
enum class TranslationQuality { PROVIDER_TRANSLATION, DICTIONARY_PARTIAL, UNSUPPORTED, REJECTED }

data class OrionTranslationResult(
    val sourceLanguage: TranslationLanguage,
    val targetLanguage: TranslationLanguage,
    val text: String,
    val quality: TranslationQuality,
    val coverage: Double,
    val providerId: String,
    val warnings: List<String> = emptyList()
)

fun interface OrionTranslationProvider {
    fun translate(text: String, source: TranslationLanguage, target: TranslationLanguage): String
}

/**
 * Translation policy: online providers are never called unless the caller
 * explicitly permits external processing. Offline dictionary output is marked
 * partial so it cannot be mistaken for fluent sentence translation.
 */
class OrionTranslationService(
    private val provider: OrionTranslationProvider? = null,
    private val maxInputCharacters: Int = 100_000,
    private val maxProviderChunkCharacters: Int = 3_500
) {
    init {
        require(maxInputCharacters in 1..500_000)
        require(maxProviderChunkCharacters in 256..8_000)
    }

    fun translate(
        text: String,
        source: TranslationLanguage,
        target: TranslationLanguage,
        allowExternalProvider: Boolean = false
    ): OrionTranslationResult {
        if (text.isBlank() || text.length > maxInputCharacters || source == target) {
            return OrionTranslationResult(source, target, "", TranslationQuality.REJECTED, 0.0, "none",
                listOf("Texte vide, trop long ou langues identiques."))
        }
        val configuredProvider = provider
        if (allowExternalProvider && configuredProvider != null) {
            return runCatching {
                val translated = splitForProvider(text).joinToString("\n") {
                    configuredProvider.translate(it, source, target)
                }
                require(translated.isNotBlank() && translated.length <= maxInputCharacters * 2) {
                    "Le fournisseur a renvoyé un résultat vide ou trop volumineux."
                }
                OrionTranslationResult(source, target, translated, TranslationQuality.PROVIDER_TRANSLATION,
                    1.0, "configured-provider")
            }.getOrElse {
                OrionTranslationResult(source, target, "", TranslationQuality.UNSUPPORTED, 0.0, "configured-provider",
                    listOf("Le fournisseur de traduction est indisponible; aucun résultat inventé n'a été produit."))
            }
        }
        val dictionary = OfflineBilingualDictionary.translate(text, source, target)
        return OrionTranslationResult(source, target, dictionary.text,
            if (dictionary.coverage > 0.0) TranslationQuality.DICTIONARY_PARTIAL else TranslationQuality.UNSUPPORTED,
            dictionary.coverage, "orion-offline-dictionary",
            listOf("Traduction lexicale partielle hors ligne; la syntaxe et le contexte peuvent nécessiter une révision."))
    }

    /** Split only at a nearby sentence/word boundary; concatenation preserves every input character. */
    private fun splitForProvider(text: String): List<String> {
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(text.length, start + maxProviderChunkCharacters)
            if (end < text.length) {
                val boundary = text.lastIndexOfAny(charArrayOf('\n', '.', '!', '?', ' '), end - 1)
                if (boundary >= start + maxProviderChunkCharacters / 2) end = boundary + 1
            }
            chunks += text.substring(start, end)
            start = end
        }
        return chunks
    }
}

data class DictionaryTranslation(val text: String, val coverage: Double)

object OfflineBilingualDictionary {
    private val frEn = mapOf(
        "bonjour" to "hello", "salut" to "hi", "merci" to "thank you", "oui" to "yes", "non" to "no",
        "eau" to "water", "maison" to "house", "livre" to "book", "ordinateur" to "computer",
        "telephone" to "phone", "reseau" to "network", "securite" to "security", "donnees" to "data",
        "document" to "document", "recherche" to "research", "connaissance" to "knowledge",
        "temps" to "time", "jour" to "day", "nuit" to "night", "monde" to "world",
        "travail" to "work", "apprendre" to "learn", "comprendre" to "understand",
        "question" to "question", "reponse" to "answer", "ordinateur" to "computer",
        "fichier" to "file", "dossier" to "folder", "memoire" to "memory", "langue" to "language",
        "francais" to "French", "anglais" to "English", "important" to "important",
        "nouveau" to "new", "ancien" to "old", "rapide" to "fast", "lent" to "slow",
        "grand" to "large", "petit" to "small", "ouvrir" to "open", "fermer" to "close",
        "chercher" to "search", "enregistrer" to "save", "traduire" to "translate"
    )
    private val enFr = frEn.entries.associate { it.value.lowercase(Locale.ROOT) to it.key }
    private val frPhrases = mapOf(
        "bonjour comment allez vous" to "hello how are you",
        "merci beaucoup" to "thank you very much",
        "je ne sais pas" to "I do not know",
        "a bientot" to "see you soon",
        "bonne journee" to "have a nice day",
        "je comprends" to "I understand"
    )
    private val enPhrases = frPhrases.entries.associate { it.value.lowercase(Locale.ROOT) to it.key }

    fun translate(text: String, source: TranslationLanguage, target: TranslationLanguage): DictionaryTranslation {
        val phraseMap = if (source == TranslationLanguage.FRENCH) frPhrases else enPhrases
        phraseMap[normalize(text).trim()]?.let { return DictionaryTranslation(it, 1.0) }
        val dictionary = if (source == TranslationLanguage.FRENCH) frEn else enFr
        val words = Regex("[\\p{L}]+|[^\\p{L}]+").findAll(text).map { it.value }.toList()
        var total = 0
        var translated = 0
        val output = words.map { token ->
            if (token.firstOrNull()?.isLetter() == true) {
                total++
                val key = normalize(token)
                val replacement = dictionary[key]
                if (replacement != null) {
                    translated++
                    if (token.first().isUpperCase()) replacement.replaceFirstChar { it.uppercase() } else replacement
                } else token
            } else token
        }.joinToString("")
        return DictionaryTranslation(output, if (total == 0) 0.0 else translated.toDouble() / total)
    }

    private fun normalize(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
}
