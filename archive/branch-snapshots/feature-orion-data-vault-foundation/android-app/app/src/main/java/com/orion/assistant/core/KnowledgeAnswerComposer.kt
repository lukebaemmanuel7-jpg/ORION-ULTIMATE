package com.orion.assistant.core

import java.text.Normalizer
import java.util.Locale

/**
 * Sélectionne des éléments documentaires pertinents pour le prompt et le secours sans LLM.
 * Ne renvoie jamais une archive entière : seules quelques phrases classées sont conservées.
 */
internal object KnowledgeAnswerComposer {
    data class Source(val title: String, val content: String)
    private data class Evidence(val source: String, val sentence: String, val score: Int)

    private val stopWords = setOf(
        "les", "des", "une", "un", "de", "du", "la", "le", "l", "d", "et", "ou",
        "a", "au", "aux", "en", "dans", "sur", "pour", "par", "avec", "est", "sont",
        "moi", "me", "tu", "il", "elle", "que", "qui", "quoi", "comment", "donne",
        "cite", "citer", "explique", "quelles", "quelle", "quels", "quel", "parties",
        "elements", "principales", "principal", "different", "differentes"
    )

    fun buildContext(query: String, sources: List<Source>, maxChars: Int = 2200): String {
        val evidence = rank(query, sources).take(8)
        if (evidence.isEmpty()) return ""
        return buildString {
            evidence.forEach { item ->
                val line = "[${item.source}] ${item.sentence}\n"
                if (length + line.length <= maxChars) append(line)
            }
        }.trim()
    }

    fun fallback(query: String, sources: List<Source>, maxSentences: Int = 5): String? {
        val evidence = rank(query, sources).take(maxSentences)
        if (evidence.isEmpty()) return null
        return buildString {
            append("Je n'ai pas de modèle conversationnel chargé. Voici les éléments pertinents retrouvés dans mes connaissances :\n")
            evidence.forEachIndexed { index, item ->
                append(index + 1).append(". ").append(item.sentence)
                if (item.source.isNotBlank()) append(" (source : ").append(item.source).append(")")
                append('\n')
            }
        }.trim()
    }

    private fun rank(query: String, sources: List<Source>): List<Evidence> {
        val terms = tokens(query).filter { it !in stopWords && it.length >= 3 }.distinct()
        if (terms.isEmpty()) return emptyList()
        val result = mutableListOf<Evidence>()
        sources.forEach { source ->
            splitSentences(source.content).forEach { sentence ->
                val normalized = normalize(sentence)
                val matched = terms.count { term -> normalized.contains(term) }
                if (matched > 0) {
                    val score = matched * 3 + if (normalized.contains(normalize(query))) 5 else 0
                    result += Evidence(source.title, sentence.take(420), score)
                }
            }
        }
        return result.distinctBy { normalize(it.sentence) }
            .sortedWith(compareByDescending<Evidence> { it.score }.thenBy { it.sentence.length })
    }

    private fun splitSentences(text: String): List<String> =
        text.replace(Regex("[\\r\\t]+"), " ")
            .split(Regex("(?<=[.!?;])\\s+|\\n+|\\s+[•*-]\\s+"))
            .map { it.trim().trimStart('•', '-', '*', ' ') }
            .filter { it.length in 20..700 }

    private fun tokens(value: String): List<String> =
        normalize(value).split(Regex("\\s+")).filter { it.isNotBlank() }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
