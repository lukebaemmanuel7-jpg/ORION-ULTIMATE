package com.orion.assistant.core

import java.text.Normalizer
import java.util.Locale

/**
 * Classificateur local déterministe et conservateur.
 * Il ne prétend pas comprendre sémantiquement une demande : il détecte des indices
 * explicites et revient à GENERAL_CHAT en cas d'ambiguïté.
 */
object ModelTaskRouter {
    fun route(text: String): ModelTask {
        val value = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), " ")
            .replace(Regex("[^a-z0-9+#.]+"), " ")
            .trim()
        if (value.isBlank()) return ModelTask.GENERAL_CHAT

        fun containsAny(vararg terms: String): Boolean = terms.any { term ->
            Regex("(^| )" + Regex.escape(term) + "( |$)").containsMatchIn(value)
        }

        return when {
            containsAny("traduis", "traduire", "translation", "translate", "en anglais", "en francais", "vers anglais", "vers francais") ->
                ModelTask.TRANSLATION
            containsAny("resume", "resumer", "synthese", "summarize", "summary", "points cles") ->
                ModelTask.SUMMARIZATION
            containsAny("code", "programme", "programmer", "debug", "bug", "kotlin", "python", "java", "javascript", "sql", "html", "css", "algorithme", "fonction") ->
                ModelTask.CODING
            containsAny("raisonne", "raisonnement", "preuve", "demontrer", "demontration", "analyse approfondie", "etape par etape", "pourquoi") ->
                ModelTask.REASONING
            else -> ModelTask.GENERAL_CHAT
        }
    }
}
