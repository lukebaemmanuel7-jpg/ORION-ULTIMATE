package com.orion.assistant.core

import java.text.Normalizer
import java.util.Locale

/**
 * Analyse les intentions sans exécuter de commande système arbitraire.
 * Les actions sensibles restent confirmées par l'interface.
 */
class OrionCommandEngine {
    enum class IntentType {
        OPEN_SETTINGS, OPEN_MODULES, OPEN_CHAT, OPEN_MEMORY, OPEN_VOICE,
        OPEN_DOCUMENTS, OPEN_INTELLIGENCE, STOP_SPEECH, WEB_SEARCH, REMEMBER,
        LEARN_KNOWLEDGE, SEARCH_KNOWLEDGE, UNKNOWN
    }

    data class ParsedCommand(val type: IntentType, val argument: String = "")

    fun parse(input: String): ParsedCommand {
        val text = input.trim()
        if (text.isEmpty()) return ParsedCommand(IntentType.UNKNOWN)

        val normalized = normalize(text)

        // L'apprentissage doit être testé avant "souviens-toi", sinon il
        // serait interprété à tort comme une simple ouverture de mémoire.
        extractAfter(normalized, "apprends que ", "apprends ")?.let { payload ->
            val separator = payload.indexOf('=').takeIf { it >= 0 }
                ?: payload.indexOf(':')
            if (separator > 0) {
                val title = payload.substring(0, separator).trim()
                val content = payload.substring(separator + 1).trim()
                if (title.isNotBlank() && content.isNotBlank()) {
                    return ParsedCommand(IntentType.LEARN_KNOWLEDGE, "$title\n$content")
                }
            }
        }

        extractAfter(normalized, "retiens que ", "souviens-toi que ", "garde en memoire que ")
            ?.let { return ParsedCommand(IntentType.REMEMBER, it) }

        extractAfter(normalized, "cherche dans mes connaissances ", "recherche dans mes connaissances ")
            ?.let { return ParsedCommand(IntentType.SEARCH_KNOWLEDGE, it) }

        extractAfter(normalized, "cherche sur internet ", "recherche sur internet ", "recherche ", "cherche ")
            ?.let { return ParsedCommand(IntentType.WEB_SEARCH, it) }

        return when {
            normalized.contains("assistant vocal") || normalized == "ouvre la voix" || normalized == "active le micro" ->
                ParsedCommand(IntentType.OPEN_VOICE)
            normalized.contains("document") || normalized.contains("fichier") ->
                ParsedCommand(IntentType.OPEN_DOCUMENTS)
            normalized.contains("intelligence") || normalized.contains("modele ia") ->
                ParsedCommand(IntentType.OPEN_INTELLIGENCE)
            normalized.contains("parametre") || normalized.contains("configuration") ->
                ParsedCommand(IntentType.OPEN_SETTINGS)
            normalized.contains("module") ->
                ParsedCommand(IntentType.OPEN_MODULES)
            normalized.contains("messagerie") || normalized.contains("conversation") ||
                normalized.contains("ouvre le chat") ->
                ParsedCommand(IntentType.OPEN_CHAT)
            normalized == "tais-toi" || normalized.contains("arrete la voix") ->
                ParsedCommand(IntentType.STOP_SPEECH)
            normalized == "memoire" || normalized == "ouvre la memoire" ||
                normalized == "montre ma memoire" ->
                ParsedCommand(IntentType.OPEN_MEMORY)
            else -> ParsedCommand(IntentType.UNKNOWN)
        }
    }

    private fun extractAfter(text: String, vararg prefixes: String): String? {
        val prefix = prefixes.firstOrNull { text.startsWith(it) } ?: return null
        return text.removePrefix(prefix).trim().takeIf { it.isNotBlank() }
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
}
