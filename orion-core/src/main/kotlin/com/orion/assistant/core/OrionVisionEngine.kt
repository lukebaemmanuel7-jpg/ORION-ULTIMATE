package com.orion.assistant.core

/** Image input is transient: the CORE never persists or uploads image bytes. */
data class OrionVisionInput(
    val bytes: ByteArray,
    val mimeType: String,
    val sourceLabel: String = "image"
)

data class OrionVisionTextBlock(
    val text: String,
    /** Null means the platform OCR adapter does not expose a calibrated confidence. */
    val confidence: Float?,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun isValid(): Boolean = text.isNotBlank() && text.length <= OrionVisionEngine.MAX_BLOCK_CHARS &&
        (confidence == null || (confidence.isFinite() && confidence in 0f..1f)) &&
        listOf(left, top, right, bottom).all { it.isFinite() && it in 0f..1f } &&
        left <= right && top <= bottom
}

data class OrionVisionOcrOutput(val blocks: List<OrionVisionTextBlock>)

fun interface OrionOcrProvider {
    /** Return null when this platform has no OCR provider installed. */
    fun recognize(image: OrionVisionInput): OrionVisionOcrOutput?
}

fun interface OrionImageUnderstandingProvider {
    /** Semantic interpretation is optional and must not be simulated when unavailable. */
    fun describe(image: OrionVisionInput, extractedText: String): String?
}

enum class OrionVisionStatus { COMPLETE, OCR_ONLY, PROVIDER_UNAVAILABLE, REJECTED }

data class OrionVisionResult(
    val status: OrionVisionStatus,
    val extractedText: String,
    val textBlocks: List<OrionVisionTextBlock>,
    val description: String?,
    val reason: String
)

/**
 * Bounded image-processing orchestration shared by Android and desktop adapters.
 * This class validates container signatures and provider output; it does not decode
 * pixels itself and does not claim OCR/semantic support without an injected provider.
 */
class OrionVisionEngine(
    private val ocrProvider: OrionOcrProvider?,
    private val understandingProvider: OrionImageUnderstandingProvider? = null
) {
    fun analyze(input: OrionVisionInput): OrionVisionResult {
        val validation = validate(input)
        if (validation != null) return rejected(validation)
        val ocr = runCatching { ocrProvider?.recognize(input) }.getOrElse {
            return rejected("Le fournisseur OCR a échoué; aucune analyse partielle n'est publiée.")
        }
        if (ocrProvider == null || ocr == null) {
            return OrionVisionResult(
                OrionVisionStatus.PROVIDER_UNAVAILABLE, "", emptyList(), null,
                "Aucun fournisseur OCR compatible n'est disponible sur cette plateforme."
            )
        }
        if (ocr.blocks.size > MAX_BLOCKS || ocr.blocks.any { !it.isValid() }) {
            return rejected("La sortie OCR dépasse les limites ou contient des coordonnées/confiances invalides.")
        }
        val text = ocr.blocks.joinToString("\n") { it.text.trim() }
            .take(MAX_TOTAL_TEXT_CHARS)
        val description = runCatching { understandingProvider?.describe(input, text) }.getOrNull()
            ?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_DESCRIPTION_CHARS)
        val status = if (description == null) OrionVisionStatus.OCR_ONLY else OrionVisionStatus.COMPLETE
        val reason = if (description == null) {
            "Texte extrait; interprétation sémantique indisponible."
        } else {
            "OCR et interprétation fournis par les adaptateurs installés."
        }
        return OrionVisionResult(status, text, ocr.blocks, description, reason)
    }

    private fun validate(input: OrionVisionInput): String? {
        if (input.bytes.isEmpty() || input.bytes.size > MAX_IMAGE_BYTES) return "Image vide ou supérieure à la limite de 12 Mio."
        val mime = input.mimeType.lowercase().substringBefore(';').trim()
        val valid = when (mime) {
            "image/png" -> input.bytes.size >= 8 &&
                input.bytes.copyOfRange(0, 8).contentEquals(PNG_SIGNATURE)
            "image/jpeg" -> input.bytes.size >= 4 &&
                input.bytes[0] == 0xff.toByte() && input.bytes[1] == 0xd8.toByte() &&
                input.bytes[input.bytes.lastIndex - 1] == 0xff.toByte() && input.bytes.last() == 0xd9.toByte()
            "image/webp" -> input.bytes.size >= 12 &&
                input.bytes.copyOfRange(0, 4).decodeToString() == "RIFF" &&
                input.bytes.copyOfRange(8, 12).decodeToString() == "WEBP"
            else -> false
        }
        if (!valid) return "Format image non pris en charge ou signature du fichier invalide."
        if (input.sourceLabel.length > 80 || input.sourceLabel.any { it.code < 0x20 || it.code == 0x7f }) {
            return "Étiquette de source invalide."
        }
        return null
    }

    private fun rejected(reason: String) =
        OrionVisionResult(OrionVisionStatus.REJECTED, "", emptyList(), null, reason)

    companion object {
        const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
        const val MAX_BLOCKS = 512
        const val MAX_BLOCK_CHARS = 4_000
        const val MAX_TOTAL_TEXT_CHARS = 100_000
        const val MAX_DESCRIPTION_CHARS = 8_000
        private val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
        )
    }
}
