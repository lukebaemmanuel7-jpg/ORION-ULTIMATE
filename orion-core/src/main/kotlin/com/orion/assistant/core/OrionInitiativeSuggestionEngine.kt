package com.orion.assistant.core

/**
 * Conservative initiative engine. It proposes a next step only when the current
 * request or answer exposes a concrete follow-up opportunity.
 */
class OrionInitiativeSuggestionEngine {
    fun suggest(
        userMessage: String,
        answer: String,
        hasWebEvidence: Boolean = false,
        hasMemoryConflicts: Boolean = false,
        hasTextConflicts: Boolean = false
    ): List<String> {
        if (userMessage.isBlank() || answer.isBlank()) return emptyList()
        val query = userMessage.lowercase()
        val response = answer.lowercase()
        val suggestions = linkedSetOf<String>()

        if (hasMemoryConflicts || hasTextConflicts) {
            suggestions += "Vérifier les éléments contradictoires avant de conserver une conclusion définitive."
        }
        if (hasWebEvidence && listOf("source", "preuve", "référence", "actualité", "recherche", "vérifier")
                .any { it in query }) {
            suggestions += "Conserver les références utiles dans la base de connaissances ORION."
        }
        if (listOf("plan", "projet", "organiser", "organisation", "étapes", "objectif", "préparer")
                .any { it in query }) {
            suggestions += "Transformer cette demande en étapes suivables et définir la prochaine échéance."
        }
        if (listOf("incertain", "incertitude", "insuffisant", "je ne peux pas confirmer")
                .any { it in response }) {
            suggestions += "Compléter les éléments manquants avec une source ou une donnée vérifiable."
        }
        return suggestions.take(2)
    }
}
