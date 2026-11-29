package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OrionDocumentPipelineTest {
    @Test fun extractsAndChunksPlainTextWithStableFingerprints() {
        val processor = OrionDocumentProcessor(chunkCharacters = 300, chunkOverlap = 20)
        val text = ("ORION analyse les documents et conserve les sources. ").repeat(20)
        val input = OrionDocumentInput("../rapport.txt", "text/plain", text.toByteArray())
        val first = processor.process(input)
        val second = processor.process(input.copy(fileName = "rapport.txt"))
        assertEquals(DocumentExtractionStatus.EXTRACTED, first.status)
        assertEquals("rapport.txt", first.fileName)
        assertTrue(first.chunks.size > 1)
        assertEquals(first.chunks.first().fingerprint, second.chunks.first().fingerprint)
    }

    @Test fun repeatedIdenticalChunksHaveDistinctOccurrenceIds() {
        val text = "A".repeat(256) + "B".repeat(256) + "A".repeat(256)
        val result = OrionDocumentProcessor(chunkCharacters = 256, chunkOverlap = 0)
            .process(OrionDocumentInput("repeat.txt", null, text.toByteArray()))
        assertEquals(3, result.chunks.size)
        assertEquals(result.chunks[0].fingerprint, result.chunks[2].fingerprint)
        assertNotEquals(result.chunks[0].id, result.chunks[2].id)
    }

    @Test fun extractsJsonAsReadableText() {
        val result = OrionDocumentProcessor().process(
            OrionDocumentInput("notes.json", "application/json", """{"orion":"ready"}""".toByteArray())
        )
        assertEquals(DocumentExtractionStatus.EXTRACTED, result.status)
        assertTrue(result.text.contains("orion"))
    }

    @Test fun stripsActiveHtmlAndDetectsFrench() {
        val html = "<html><script>ignore this</script><body>Bonjour, ceci est un document avec des informations importantes.</body></html>"
        val result = OrionDocumentProcessor().process(OrionDocumentInput("page.html", "text/html", html.toByteArray()))
        assertFalse(result.text.contains("ignore this"))
        assertEquals(OrionDocumentLanguage.FRENCH, result.language)
    }


    @Test fun docxReadsOnlyAllowlistedTextXml() {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write("<w:document><w:p><w:r><w:t>Bonjour document ORION</w:t></w:r></w:p></w:document>".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/embeddings/ignored.xml"))
            zip.write("<evil>must not be read</evil>".toByteArray())
            zip.closeEntry()
        }
        val result = OrionDocumentProcessor().process(
            OrionDocumentInput("report.docx", null, output.toByteArray())
        )
        assertEquals(DocumentExtractionStatus.EXTRACTED, result.status)
        assertTrue(result.text.contains("Bonjour document ORION"))
        assertFalse(result.text.contains("must not be read"))
    }

    @Test fun pdfRequiresExplicitPlatformExtractorAndOcr() {
        val bytes = byteArrayOf(1, 2, 3)
        val noAdapter = OrionDocumentProcessor().process(OrionDocumentInput("scan.pdf", "application/pdf", bytes))
        assertEquals(DocumentExtractionStatus.UNSUPPORTED, noAdapter.status)
        val withAdapter = OrionDocumentProcessor(
            pdfExtractor = OrionPdfTextExtractor { _, _ -> "" },
            ocrExtractor = OrionOcrExtractor { _, _ -> "This is a document with information and the contents." }
        ).process(OrionDocumentInput("scan.pdf", "application/pdf", bytes), allowOcr = true)
        assertEquals(DocumentExtractionStatus.EXTRACTED, withAdapter.status)
    }

    @Test fun oversizedAndInvalidUtf8InputsAreRejected() {
        val tooLarge = OrionDocumentProcessor(maxInputBytes = 4)
            .process(OrionDocumentInput("x.txt", null, ByteArray(5)))
        assertEquals(DocumentExtractionStatus.LIMIT_EXCEEDED, tooLarge.status)
        val invalid = OrionDocumentProcessor().process(OrionDocumentInput("x.txt", null, byteArrayOf(0xc3.toByte(), 0x28)))
        assertEquals(DocumentExtractionStatus.INVALID_ENCODING, invalid.status)
    }


    @Test fun documentKnowledgeRequiresExplicitChunkSelection() {
        val document = OrionDocumentProcessor().process(
            OrionDocumentInput("notes.txt", "text/plain", "Document content and information.".toByteArray())
        )
        val saved = mutableListOf<String>()
        val coordinator = OrionDocumentKnowledgeCoordinator(
            OrionDocumentKnowledgeSink { _, _, chunk, selected ->
                if (selected) saved += chunk.id
                selected
            }
        )
        assertEquals(0, coordinator.acquire(document, emptySet()))
        assertEquals(1, coordinator.acquire(document, setOf(document.chunks.first().id)))
        assertEquals(1, saved.size)
    }

    @Test fun translationProviderChunksAtWordBoundariesAndPreservesInput() {
        val received = mutableListOf<String>()
        val service = OrionTranslationService(
            OrionTranslationProvider { value, _, _ -> received += value; value.uppercase() },
            maxInputCharacters = 1000,
            maxProviderChunkCharacters = 256
        )
        val input = "a".repeat(255) + " " + "b".repeat(300)
        val result = service.translate(input, TranslationLanguage.FRENCH, TranslationLanguage.ENGLISH, true)
        assertEquals(TranslationQuality.PROVIDER_TRANSLATION, result.quality)
        assertEquals(input, received.joinToString(""))
        assertTrue(received.first().endsWith(" "))
        assertTrue(received.drop(1).all { it.startsWith("b") })
    }

    @Test fun translationRejectsOversizedProviderOutputInsteadOfTruncating() {
        val service = OrionTranslationService(
            OrionTranslationProvider { _, _, _ -> "x".repeat(601) },
            maxInputCharacters = 300
        )
        val result = service.translate("bonjour", TranslationLanguage.FRENCH, TranslationLanguage.ENGLISH, true)
        assertEquals(TranslationQuality.UNSUPPORTED, result.quality)
        assertTrue(result.text.isEmpty())
    }

    @Test fun dictionaryTranslationIsExplicitlyMarkedPartialAndProviderRequiresConsent() {
        var calls = 0
        val service = OrionTranslationService(OrionTranslationProvider { value, _, _ -> calls++; "translated:$value" })
        val offline = service.translate("Bonjour ORION", TranslationLanguage.FRENCH, TranslationLanguage.ENGLISH)
        assertEquals(TranslationQuality.DICTIONARY_PARTIAL, offline.quality)
        assertEquals(0, calls)
        val phrase = service.translate("Merci beaucoup", TranslationLanguage.FRENCH, TranslationLanguage.ENGLISH)
        assertEquals("thank you very much", phrase.text)
        val online = service.translate("Bonjour", TranslationLanguage.FRENCH, TranslationLanguage.ENGLISH, true)
        assertEquals(TranslationQuality.PROVIDER_TRANSLATION, online.quality)
        assertEquals(1, calls)
    }
}
