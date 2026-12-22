package com.orion.assistant.core

/**
 * Strict UTF-8 and size policy for user-selected text document imports.
 * This deliberately does not parse PDF, office formats, or binary files.
 */
object OrionTextDocumentPolicy {
    const val MAX_BYTES: Int = 256 * 1024
    const val MAX_CHARACTERS: Int = 24_000

    fun decode(bytes: ByteArray): String {
        require(bytes.size <= MAX_BYTES) {
            "Document trop volumineux : limite de 256 Kio."
        }
        val decoded = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes))
            .toString()
        val text = decoded.replace("\u0000", "").trim().take(MAX_CHARACTERS)
        require(text.isNotBlank()) {
            "Le document ne contient aucun texte exploitable."
        }
        return text
    }
}
