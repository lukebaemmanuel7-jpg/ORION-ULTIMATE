package com.orion.assistant.core

import java.text.Normalizer
import java.util.Locale

/** Planification symbolique compacte : améliore le rappel sans fabriquer de faits. */
internal object OrionReasoningCore {
    enum class Intent { DEFINITION, EXPLANATION, COMPARISON, CAUSE, STEPS, SUMMARY, TROUBLESHOOTING, RECOMMENDATION, PLANNING, CALCULATION, PERSONAL, FACTUAL }
    data class QueryPlan(val intent: Intent, val terms: List<String>, val focus: String, val needsStructuredAnswer: Boolean)

    // Mots grammaticaux français/anglais exclus du classement : ils ne doivent pas
    // prendre la place des notions réellement recherchées.
    // Sigles techniques courts utiles à la recherche (IA, IP, Wi-Fi, OS, PC…).
    private val shortTechnicalTerms = setOf("ia", "ip", "wi", "fi", "os", "pc", "tv", "ui", "ux")

    private val stopWords = setOf(
        "a","ai","aie","aient","ainsi","alors","au","aucun","aucune","aux","avec","avez","avoir",
        "bonjour","bonsoir","ce","ceci","cela","celle","celles","celui","ces","cet","cette","ceux",
        "chaque","chez","combien","comme","comment","dans","de","des","du","dedans","dehors","depuis",
        "derriere","devant","donc","dont","elle","elles","en","encore","entre","est","et","etre",
        "eux","fait","faire","fais","faites","fois","font","here","how","i","il","ils","ici","je",
        "la","le","les","leur","leurs","lui","ma","mais","me","mes","moi","mon","ne","ni","nos",
        "notre","nous","on","ou","par","parce","pas","peu","peut","peuvent","plus","pour","pourquoi",
        "qu","quand","que","quel","quelle","quelles","quels","qui","quoi","raconte","sais","connais","connait","connaissez","sa","sans","se","ses",
        "si","soi","son","sont","sous","sur","ta","te","tes","toi","ton","tous","tout","toute",
        "toutes","tu","un","une","vos","votre","vous","y","the","and","for","from","what","when",
        "where","which","who","why","with","your","me","my"
    )

    fun plan(question: String): QueryPlan {
        val q = normalize(question)
        val terms = q.split(Regex("\\s+"))
            .filter { (it.length >= 3 && it !in stopWords) || it in shortTechnicalTerms }
            .distinct().take(14)
        val personal = Regex("\\b(je|j|me|moi|mon|ma|mes|nous|notre|nos|tu|toi|ton|ta|tes|souviens|souvenir)\\b")
            .containsMatchIn(q) || q.contains("memoire personnelle")
        val intent = when {
            // Une charte qui interdit ou encadre les diagnostics est une instruction,
            // pas une demande de dépannage. Évite les faux positifs sur les textes collés.
            isBehaviorInstruction(q) -> Intent.FACTUAL
            matches(q, "ne fonctionne pas", "ne marche pas", "ne demarre pas", "ne repond pas", "comment reparer", "reparer", "reparation", "resoudre", "corriger", "en panne", "depannage", "diagnostic", "erreur", "bug", "probleme", "bloque", "echec") -> Intent.TROUBLESHOOTING
            matches(q, "compare", "comparaison", "difference entre", "differences entre", "versus", "contre") -> Intent.COMPARISON
            matches(q, "calcule", "calculer", "combien fait", "combien font", "pourcentage de", "convertis", "conversion") -> Intent.CALCULATION
            matches(q, "recommande", "recommandes", "recommander", "recommandation", "conseille", "conseilles", "conseiller", "conseil", "meilleur", "meilleure", "quel outil", "quelle application") -> Intent.RECOMMENDATION
            matches(q, "planifie", "planifier", "organise", "organiser", "fais un programme", "prepare un planning", "planning", "programme", "calendrier") -> Intent.PLANNING
            matches(q, "etapes", "comment faire", "procedure", "methode", "marche a suivre", "comment installer", "comment construire") -> Intent.STEPS
            matches(q, "resume", "resumer", "synthese", "en bref", "points essentiels") -> Intent.SUMMARY
            matches(q, "pourquoi", "cause", "causes", "origine", "raison") -> Intent.CAUSE
            matches(q, "explique", "expliquer", "fonctionne", "fonctionnement", "developpe", "decris", "decrire") -> Intent.EXPLANATION
            matches(q, "definition", "definis", "signifie", "c est quoi", "qu est ce que") -> Intent.DEFINITION
            personal -> Intent.PERSONAL
            else -> Intent.FACTUAL
        }
        val structured = intent in setOf(
            Intent.COMPARISON, Intent.STEPS, Intent.SUMMARY, Intent.EXPLANATION,
            Intent.TROUBLESHOOTING, Intent.RECOMMENDATION, Intent.PLANNING, Intent.CALCULATION
        )
        return QueryPlan(intent, terms, terms.joinToString(" "), structured)
    }

    /** Couverture pondérée : formes fléchies et accents ne pénalisent plus le rappel. */
    fun score(terms: List<String>, text: String, title: String = ""): Int {
        if (terms.isEmpty() || text.isBlank()) return 0
        val body = normalize(text)
        val words = body.split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()
        val heading = normalize(title).split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()
        var points = 0
        var covered = 0
        terms.forEach { raw ->
            val term = normalize(raw)
            val exact = term in words
            val root = stem(term)
            val stemMatch = !exact && root.length >= 4 && words.any { token ->
                val tokenRoot = stem(token)
                tokenRoot.length >= 4 && tokenRoot == root
            }
            if (exact) { points += 4; covered++ }
            else if (stemMatch) { points += 2; covered++ }
            if (term in heading || (term.length >= 5 && heading.any { it.startsWith(term.take(5)) })) points += 2
        }
        if (terms.size >= 2 && body.contains(terms.take(2).joinToString(" "))) points += 3
        if (covered == terms.size && terms.size >= 2) points += 2
        return points
    }

    /** Retient les meilleures phrases, puis restaure leur ordre dans le document. */
    fun selectEvidence(text: String, terms: List<String>, maxSentences: Int = 3, maxChars: Int = 900): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= maxChars) return clean
        val sentences = clean.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.length >= 20 }
        val chosen = sentences.mapIndexed { index, sentence -> Triple(index, sentence, score(terms, sentence)) }
            .filter { it.third > 0 }
            .sortedWith(compareByDescending<Triple<Int, String, Int>> { it.third }.thenBy { it.first })
            .take(maxSentences).sortedBy { it.first }
        if (chosen.isEmpty()) return clean.take(maxChars)
        val output = StringBuilder()
        chosen.forEach { item ->
            val sentence = item.second
            val extra = sentence.length + if (output.isEmpty()) 0 else 1
            if (output.length + extra <= maxChars) {
                if (output.isNotEmpty()) output.append(' ')
                output.append(sentence)
            }
        }
        return output.toString().ifBlank { clean.take(maxChars) }
    }

    /** Réduction morphologique prudente : suffixes français fréquents uniquement. */
    private fun stem(value: String): String {
        val word = normalize(value)
        val suffixes = listOf(
            "issements", "issement", "atrices", "ateurs", "ations", "ements",
            "ement", "atrice", "ateur", "ation", "iques", "ique", "istes",
            "iste", "ances", "ence", "ées", "es", "s", "ée", "és", "e"
        )
        val suffix = suffixes.firstOrNull { word.length - it.length >= 4 && word.endsWith(it) }
        return if (suffix == null) word else word.dropLast(suffix.length)
    }

    fun intentLabel(intent: Intent): String = when (intent) {
        Intent.DEFINITION -> "Définition"
        Intent.EXPLANATION -> "Explication"
        Intent.COMPARISON -> "Comparaison"
        Intent.CAUSE -> "Causes et raisons"
        Intent.STEPS -> "Démarche"
        Intent.SUMMARY -> "Synthèse"
        Intent.TROUBLESHOOTING -> "Diagnostic et dépannage"
        Intent.RECOMMENDATION -> "Conseil et recommandation"
        Intent.PLANNING -> "Planification"
        Intent.CALCULATION -> "Calcul et conversion"
        Intent.PERSONAL -> "Mémoire personnelle"
        Intent.FACTUAL -> "Recherche factuelle"
    }

    private fun isBehaviorInstruction(value: String): Boolean {
        val directive = matches(
            value,
            "a partir de maintenant", "instructions fondamentales", "charte de fonctionnement",
            "corrige ton comportement", "correction de ton comportement",
            "ne transforme pas", "ne produis aucun diagnostic", "ne presente pas",
            "ne me presente pas", "ta priorite est", "comprends d abord mon intention",
            "reponds naturellement", "confirme simplement que tu as compris"
        )
        val diagnosticProhibition =
            Regex("\\b(?:ne|n)\\b.{0,70}\\b(?:pas|aucun|aucune|jamais)\\b.{0,40}\\bdiagnostic\\b")
                .containsMatchIn(value) ||
            Regex("\\b(?:pas de|sans|aucun|aucune)\\s+diagnostic\\b")
                .containsMatchIn(value) ||
            Regex("\\bdiagnostic\\b.{0,90}\\b(?:uniquement|seulement)\\b.{0,70}\\b(?:demande|demander|sollicite)\\b")
                .containsMatchIn(value)
        return directive || diagnosticProhibition
    }

    private fun matches(value: String, vararg options: String) =
        options.any { option -> Regex("(^| )" + Regex.escape(option) + "($| )").containsMatchIn(value) }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}