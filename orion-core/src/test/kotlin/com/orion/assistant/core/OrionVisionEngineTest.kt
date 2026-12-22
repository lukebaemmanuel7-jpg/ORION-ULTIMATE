package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OrionVisionEngineTest {
    private fun jpeg(): ByteArray = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 1, 2, 0xff.toByte(), 0xd9.toByte())

    @Test fun rejectsMimeSpoofingAndOversizedImages() {
        val engine = OrionVisionEngine(OrionOcrProvider { OrionVisionOcrOutput(emptyList()) })
        assertEquals(OrionVisionStatus.REJECTED, engine.analyze(OrionVisionInput(jpeg(), "image/png")).status)
        assertEquals(
            OrionVisionStatus.REJECTED,
            engine.analyze(OrionVisionInput(ByteArray(OrionVisionEngine.MAX_IMAGE_BYTES + 1), "image/jpeg")).status
        )
    }

    @Test fun reportsUnavailableWithoutPretendingOcrSucceeded() {
        val result = OrionVisionEngine(null).analyze(OrionVisionInput(jpeg(), "image/jpeg"))
        assertEquals(OrionVisionStatus.PROVIDER_UNAVAILABLE, result.status)
        assertTrue(result.extractedText.isEmpty())
    }

    @Test fun returnsValidatedOcrAndOptionalSemanticDescription() {
        val block = OrionVisionTextBlock("ORION", 0.98f, 0.1f, 0.2f, 0.8f, 0.4f)
        val engine = OrionVisionEngine(
            OrionOcrProvider { OrionVisionOcrOutput(listOf(block)) },
            OrionImageUnderstandingProvider { _, text -> "Texte détecté : $text" }
        )
        val result = engine.analyze(OrionVisionInput(jpeg(), "image/jpeg"))
        assertEquals(OrionVisionStatus.COMPLETE, result.status)
        assertEquals("ORION", result.extractedText)
        assertEquals("Texte détecté : ORION", result.description)
    }

    @Test fun rejectsInvalidProviderCoordinatesAndConfidence() {
        val invalid = OrionVisionTextBlock("texte", 1.5f, 0f, 0f, 1f, 1f)
        val result = OrionVisionEngine(OrionOcrProvider { OrionVisionOcrOutput(listOf(invalid)) })
            .analyze(OrionVisionInput(jpeg(), "image/jpeg"))
        assertEquals(OrionVisionStatus.REJECTED, result.status)
        assertTrue(result.textBlocks.isEmpty())
    }
}
