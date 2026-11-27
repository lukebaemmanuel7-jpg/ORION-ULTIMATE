package com.orion.assistant.core

/**
 * Analyse les intentions de navigation sans exécuter de commandes arbitraires.
 * L'interface existante garde la responsabilité de demander confirmation et d'agir.
 */
class OrionCommandEngine {
    enum class IntentType { OPEN_SETTINGS, OPEN_MODULES, OPEN_CHAT, OPEN_MEMORY, STOP_SPEECH, WEB_SEARCH, REMEMBER, UNKNOWN }
    data class ParsedCommand(val type: IntentType, val argument: String = "")

    fun parse(input: String): ParsedCommand {
        val text = input.trim()
        val lower = text.lowercase()
        return when {
            lower.contains("paramètre") || lower.contains("configuration") ->
                ParsedCommand(IntentType.OPEN_SETTINGS)
            lower.contains("module") ->
                ParsedCommand(IntentType.OPEN_MODULES)
            lower.contains("messagerie") || lower.contains("conversation") || lower.contains("ouvre le chat") ->
                ParsedCommand(IntentType.OPEN_CHAT)
            lower.contains("mémoire") || lower.contains("souviens-toi") ->
                ParsedCommand(IntentType.OPEN_MEMORY)
            lower.contains("arrête la voix") || lower == "tais-toi" ->
                ParsedCommand(IntentType.STOP_SPEECH)
            lower.startsWith("recherche ") || lower.startsWith("cherche sur internet ") ->
                ParsedCommand(IntentType.WEB_SEARCH, text.substringAfter(' ').trim())
            lower.startsWith("retiens que ") || lower.startsWith("souviens-toi que ") ->
                ParsedCommand(IntentType.REMEMBER, text.substringAfter("que", "").trim())
            else -> ParsedCommand(IntentType.UNKNOWN)
        }
    }
}
