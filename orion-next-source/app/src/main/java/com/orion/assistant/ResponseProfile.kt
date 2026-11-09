package com.orion.assistant

import java.text.Normalizer
import java.util.Locale

/** Profil de réponse déterministe : adapte le niveau d'explication et l'appellation au domaine. */
internal object ResponseProfile {
    private fun norm(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace('’', '\'').trim()

    private val domains = linkedMapOf(
        "technologie" to listOf("informatique", "ordinateur", "android", "logiciel", "programmation", "reseau", "internet", "telephone", "cpu", "processeur", "ram", "application", "code", "ia", "intelligence artificielle", "cybersecurite", "base de donnees", "serveur", "algorithme", "systeme d'exploitation", "electronique", "circuit", "telecommunication"),
        "sciences" to listOf("science", "physique", "chimie", "mathematique", "maths", "biologie", "energie", "atome", "formule", "photosynthese", "gravite", "cellule", "genetique", "molecule", "thermodynamique", "astronomie", "geologie"),
        "education" to listOf("cours", "apprendre", "exercice", "pedagogie", "grammaire", "didactique", "enseignement", "dissertation", "orthographe", "lecon", "formation"),
        "langues" to listOf("traduction", "traduis", "anglais", "francais", "dictionnaire", "vocabulaire", "conjugaison", "syntaxe", "expression idiomatique"),
        "histoire" to listOf("histoire", "civilisation", "guerre", "empire", "historique", "revolution", "antiquite", "colonisation"),
        "geographie" to listOf("geographie", "pays", "ville", "continent", "climat", "population", "fleuve", "relief", "cartographie"),
        "strategie" to listOf("strategie", "plan", "priorite", "objectif", "organisation", "decision", "planification", "analyse de risque"),
        "projet_orion" to listOf("orion", "apk", "android studio", "gradle", "llama", "gguf", "interface"),
        "creation" to listOf("dessin", "art", "creation", "design", "musique", "ecriture", "illustration", "photographie"),
        "economie" to listOf("economie", "budget", "commerce", "entreprise", "marche", "finance", "comptabilite", "investissement"),
        "sante" to listOf("sante", "medecine", "corps", "symptome", "maladie", "nutrition", "anatomie", "prevention")
    )

    private val defaults = mapOf(
        "technologie" to "Chef", "sciences" to "Monsieur", "education" to "Monsieur",
        "langues" to "Emmanu", "histoire" to "Monsieur", "geographie" to "Monsieur",
        "strategie" to "Maître", "projet_orion" to "Chef", "creation" to "Emmanu",
        "economie" to "Monsieur", "sante" to "Monsieur", "general" to "Monsieur"
    )

    private fun containsTerm(text: String, term: String): Boolean {
        val escaped = Regex.escape(term)
        return Regex("(?<![\\\\p{L}\\\\p{N}_])$escaped(?![\\\\p{L}\\\\p{N}_])").containsMatchIn(text)
    }

    fun domain(query: String): String {
        val q = norm(query)
        return domains.entries.mapNotNull { (domain, words) ->
            words.filter { containsTerm(q, it) }.maxByOrNull { it.length }?.let { domain to it.length }
        }.maxWithOrNull(compareBy<Pair<String, Int>> { it.second }
            .thenBy { -domains.keys.indexOf(it.first) })?.first ?: "general"
    }

    fun appellation(query: String, settings: OrionSettings): String {
        val key = domain(query)
        return settings.appellation(key).ifBlank { defaults[key] ?: "Monsieur" }
    }

    fun instruction(query: String, settings: OrionSettings): String {
        val d = domain(query)
        val level = when (settings.responseDepth) {
            "concis" -> "Réponse concise : donne d'abord l'essentiel, sans digression."
            "approfondi" -> "Réponse approfondie : définis les notions, expose les mécanismes et leurs liens, les causes, conséquences, exemples, limites et incertitudes. Structure avec des titres lorsque cela aide."
            else -> "Réponse développée : explique le contexte, les notions importantes, le fonctionnement, les exemples utiles et les limites, avec une structure claire."
        }
        val specialty = when (d) {
            "technologie", "projet_orion" -> "Pour la technique, détaille architecture, composants, dépendances, compatibilité, sécurité, tests et limites pratiques. Ne prétends jamais qu'un code a été compilé ou testé si ce n'est pas le cas."
            "sciences" -> "Pour les sciences, distingue observation, modèle, loi, hypothèse et approximation ; donne les unités et explique les mécanismes."
            "education" -> "Pour l'enseignement, pars des bases, définis le vocabulaire, progresse par étapes et illustre par un exemple compréhensible."
            "langues" -> "Pour les langues, respecte le sens, le registre, le contexte et les expressions idiomatiques ; signale les ambiguïtés."
            "histoire" -> "Pour l'histoire, situe les faits dans le temps et l'espace, distingue causes, événements, conséquences et débats historiques."
            "geographie" -> "Pour la géographie, situe les lieux, distingue données physiques, humaines et économiques et précise les limites des chiffres."
            "strategie" -> "Pour la stratégie, présente objectif, options, contraintes, risques, priorités et étapes vérifiables."
            "creation" -> "Pour la création, expose l'intention, les choix de conception et des pistes concrètes sans imposer un seul style."
            "economie" -> "Pour l'économie, explicite les hypothèses, les ordres de grandeur, les risques et l'incertitude ; ne présente pas une projection comme une certitude."
            "sante" -> "Pour la santé, reste informatif, prudent et fondé sur des connaissances générales ; ne pose pas de diagnostic et recommande un professionnel pour une situation personnelle."
            else -> "Adapte le niveau technique au sujet et au contexte de la question."
        }
        return "Domaine détecté : $d. ${appellation(query, settings)} est l'appellation à employer naturellement une seule fois au début si cela convient. $level $specialty Distingue faits établis, interprétations et incertitudes. N'invente ni source, ni capacité, ni résultat de test."
    }

    fun decorateOffline(query: String, answer: String, settings: OrionSettings): String {
        if (!isExplanatory(query) || answer.isBlank()) return answer
        val title = appellation(query, settings)
        if (answer.startsWith("$title,") || answer.startsWith("$title ")) return answer
        return "$title, voici ce que je peux établir.\\n\\n$answer"
    }

    fun isExplanatory(query: String): Boolean {
        val q = norm(query)
        return listOf("explique", "definition", "que sais-tu", "que sais tu", "parle-moi", "parle moi", "comment fonctionne", "pourquoi", "quelle est la difference", "qu'est-ce").any { q.startsWith(it) }
    }

    fun defaultAppellations(): Map<String, String> = defaults
}
