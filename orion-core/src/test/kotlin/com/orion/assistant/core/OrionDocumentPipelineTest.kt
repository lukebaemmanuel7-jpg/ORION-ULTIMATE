package com.orion.assistant.core

import org.junit.Assert.*
import org.junit.Test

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

    @Test fun stripsActiveHtmlAndDetectsFrench() {
        val html = "<html><script>ignore this</script><body>Bonjour, ceci est un document avec des informations importantes.</body></html>"
        val result = OrionDocumentProcessor().process(OrionDocumentInput("page.html", "text/html", html.toByteArray()))
        assertFalse(result.text.contains("ignore this"))
        assertEquals(OrionDocumentLanguage.FRENCH, result.language)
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

    @Test fun dictionaryTranslationIsExplicitlyMarkedPartialAndProviderRequiresConsent() {
        var calls = 0
        val service = OrionTranslationService(OrionTranslationProvider { value, _, _ -> calls++; "translated:$value" })
        val offline = service.translate("Bonjour ORION", TranslationLanguage.FRENCH, TranslationLanguage.ENGLISH)
        assertEquals(TranslationQuality.DICTIONARY_PARTIAL, offline.quality)
        assertEquals(0, calls)
        val online = service.translate("Bonjour", TranslationLanguage.FRENCH, TranslationLanguage.ENGLISH, true)
        assertEquals(TranslationQuality.PROVIDER_TRANSLATION, online.quality)
        assertEquals(1, calls)
    }
}
