package com.orion.assistant.core

import java.net.URI
import java.text.Normalizer
import java.util.Locale

/** Bounded extraction of traceable Web propositions; extraction is not verification. */
data class OrionWebClaimCandidate(
    val candidateId: String,
    val proposition: String,
    val exactExcerpt: String,
    val sourceUri: String,
    val sourceTitle: String
)

object OrionWebClaimExtractor {
    private const val MAX_ITEMS = 20
    private const val MAX_TEXT_PER_SOURCE = 12_000
    private const val MAX_CANDIDATES = 40
    private const val MAX_PROPOSITION_CHARS = 600

    fun extract(sources: List<OrionKnowledgeItem>, maxCandidates: Int = MAX_CANDIDATES): List<OrionWebClaimCandidate> {
        require(maxCandidates in 1..MAX_CANDIDATES)
        val output = mutableListOf<OrionWebClaimCandidate>()
        sources.take(MAX_ITEMS).forEachIndexed { sourceIndex, item ->
            if (output.size >= maxCandidates) return@forEachIndexed
            val uri = validatedSource(item.source) ?: return@forEachIndexed
            sentenceCandidates(item.content.take(MAX_TEXT_PER_SOURCE)).forEachIndexed { sentenceIndex, sentence ->
                if (output.size >= maxCandidates) return@forEachIndexed
                val clean = sentence.trim().take(MAX_PROPOSITION_CHARS)
                if (!isCandidate(clean)) return@forEachIndexed
                val normalized = normalize(clean)
                output += OrionWebClaimCandidate(
                    candidateId = "web-$sourceIndex-$sentenceIndex-${normalized.hashCode().toUInt().toString(16)}",
                    proposition = clean,
                    exactExcerpt = clean,
                    sourceUri = uri,
                    sourceTitle = item.title.take(180)
                )
            }
        }
        return output.distinctBy { it.sourceUri to normalize(it.proposition) }.take(maxCandidates)
    }

    private fun sentenceCandidates(text: String): List<String> =
        text.replace(Regex("(?m)^[•*\\-]\\s*"), "")
            .split(Regex("(?<=[.!?])\\s+|\\n+"))
            .map { it.trim().trim('"', '“', '”', '«', '»', ' ') }
            .filter { it.length in 24..MAX_PROPOSITION_CHARS }

    private fun isCandidate(value: String): Boolean {
        val words = value.split(Regex("\\s+"))
        if (words.size < 5) return false
        val normalized = normalize(value)
        if (normalized.startsWith("http ") || normalized.startsWith("source ")) return false
        return value.any(Char::isLetter) && value.any(Char::isDigit) ||
            words.size >= 7 && words.any { it.length >= 4 }
    }

    private fun validatedSource(raw: String?): String? = runCatching {
        val uri = URI(raw?.trim() ?: return null).normalize()
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        require(scheme == "https" || scheme == "http")
        require(!uri.host.isNullOrBlank() && uri.userInfo == null)
        URI(scheme, null, uri.host.lowercase(Locale.ROOT), uri.port,
            uri.path?.takeIf(String::isNotEmpty), uri.query, null).toASCIIString()
    }.getOrNull()

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim().replace(Regex("\\s+"), " ")
}
