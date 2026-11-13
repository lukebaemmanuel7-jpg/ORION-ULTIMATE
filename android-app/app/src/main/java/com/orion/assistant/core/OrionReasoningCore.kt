package com.orion.assistant.core

import java.text.Normalizer
import java.util.Locale

/** Raisonnement symbolique léger : planifie les requêtes et classe les preuves sans inventer de faits. */
internal object OrionReasoningCore {
    enum class Intent { DEFINITION, EXPLANATION, COMPARISON, CAUSE, STEPS, SUMMARY, PERSONAL, FACTUAL }
    data class QueryPlan(val intent: Intent, val terms: List<String>, val focus: String, val needsStructuredAnswer: Boolean)

    private val stopWords = setOf(
        "alors","avec","avez","avoir","bonjour","comment","dans","depuis","des","elle","elles",
        "est","faire","fait","fais","fois","ici","leur","leurs","mais","mes","moi","mon","nous",
        "notre","pour","pourquoi","quand","que","quel","quelle","quelles","quels","qui","quoi",
        "sais","sans","son","sont","sous","sur","tes","toi","ton","tous","tout","toute","toutes",
        "une","vous","votre","vos","etre","cette","cela","ceci","peux","peut","peuvent","explique",
        "expliquez","donne","donner","dis","dit","parle","parler","presente"
    )

    fun plan(question: String): QueryPlan {
        val q = normalize(question)
        val terms = q.split(Regex("\\s+")).filter { it.length >= 3 && it !in stopWords }.distinct().take(14)
        val intent = when {
            hasAny(q, "compare", "difference", "versus", "contre", "comparaison") -> Intent.COMPARISON
            hasAny(q, "etapes", "comment faire", "procedure", "methode") -> Intent.STEPS
            hasAny(q, "resume", "resumer", "synthese", "en bref") -> Intent.SUMMARY
            hasAny(q, "pourquoi", "cause", "origine", "raison") -> Intent.CAUSE
            hasAny(q, "explique", "expliquer", "fonctionne", "fonctionnement", "developpe") -> Intent.EXPLANATION
            hasAny(q, "definition", "definis", "signifie", "c est quoi", "qu est ce que") -> Intent.DEFINITION
            Regex("\\b(mon|ma|mes|moi|je|nous|notre|nos|souviens)\\b").containsMatchIn(q) || q.contains("memoire personnelle") -> Intent.PERSONAL
            else -> Intent.FACTUAL
        }
        return QueryPlan(intent, terms, terms.joinToString(" "), intent in setOf(Intent.COMPARISON, Intent.STEPS, Intent.SUMMARY, Intent.EXPLANATION))
    }

    /** Score combinant couverture, présence exacte, expression contiguë et pertinence du titre. */
    fun score(terms: List<String>, text: String, title: String = ""): Int {
        if (terms.isEmpty() || text.isBlank()) return 0
        val body = normalize(text)
        val words = body.split(Regex("\\s+")).toSet()
        val heading = normalize(title).split(Regex("\\s+")).toSet()
        var points = 0
        var covered = 0
        terms.forEach { term ->
            if (term in words) { points += 3; covered++ }
            else if (term.length >= 5 && body.contains(term)) { points += 2; covered++ }
            if (term in heading) points += 2
        }
        if (terms.size >= 2 && body.contains(terms.take(2).joinToString(" "))) points += 3
        if (covered == terms.size && terms.size >= 2) points += 2
        return points
    }

    /** Sélectionne les phrases les plus liées à la question, tout en gardant leur ordre d'origine. */
    fun selectEvidence(text: String, terms: List<String>, maxSentences: Int = 3, maxChars: Int = 900): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= maxChars) return clean
        val sentences = clean.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.length >= 28 }
        val chosen = sentences.mapIndexed { index, sentence -> Triple(index, sentence, score(terms, sentence)) }
            .filter { it.third > 0 }
            .sortedWith(compareByDescending<Triple<Int, String, Int>> { it.third }.thenBy { it.first })
            .take(maxSentences).sortedBy { it.first }
        if (chosen.isEmpty()) return clean.take(maxChars)
        val output = StringBuilder()
        chosen.forEach { item ->
            val sentence = item.second
            if (output.length + sentence.length + 1 <= maxChars) {
                if (output.isNotEmpty()) output.append(' ')
                output.append(sentence)
            }
        }
        return output.toString().ifBlank { clean.take(maxChars) }
    }

    fun intentLabel(intent: Intent): String = when (intent) {
        Intent.DEFINITION -> "Définition"
        Intent.EXPLANATION -> "Explication"
        Intent.COMPARISON -> "Comparaison"
        Intent.CAUSE -> "Causes et raisons"
        Intent.STEPS -> "Démarche"
        Intent.SUMMARY -> "Synthèse"
        Intent.PERSONAL -> "Mémoire personnelle"
        Intent.FACTUAL -> "Recherche factuelle"
    }

    private fun hasAny(value: String, vararg options: String) = options.any { value.contains(it) }
    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}