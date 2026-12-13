package com.orion.assistant.core

import java.text.Normalizer

/**
 * Conservative, deterministic intent-to-plan adapter for the installed
 * specialist set. It adds bounded memory/research tasks, routes explicit learning
 * requests to the pedagogy specialist, and registers Watchtower sources only for
 * clear monitoring requests. This is not an LLM planner and never invents agents.
 */
object OrionAgentPlanBuilder {
    fun build(request: String): OrionAgentPlan {
        val original = request.trim()
        require(original.isNotEmpty()) { "La demande ne peut pas être vide." }
        require(original.length <= MAX_REQUEST_CHARACTERS) { "La demande dépasse la limite autorisée." }

        val normalized = normalize(original)
        val tasks = mutableListOf<OrionAgentTask>()
        val dependencies = linkedSetOf<String>()

        if (MEMORY_INTENT.any(normalized::contains)) {
            tasks += OrionAgentTask(
                id = "retrieve-memory",
                agentId = OrionBuiltInSpecialists.MEMORY,
                instruction = "Retrouver les éléments pertinents dans la mémoire ORION pour cette demande : $original"
            )
            dependencies += "retrieve-memory"
        }

        if (RESEARCH_INTENT.any(normalized::contains)) {
            tasks += OrionAgentTask(
                id = "research-web",
                agentId = OrionBuiltInSpecialists.RESEARCH,
                instruction = original
            )
            dependencies += "research-web"
        }

        if (WATCH_INTENT.any(normalized::contains)) {
            tasks += OrionAgentTask(
                id = "register-watches",
                agentId = OrionBuiltInSpecialists.WATCHTOWER,
                instruction = original
            )
            dependencies += "register-watches"
        }

        val finalAgent = if (PEDAGOGY_INTENT.any(normalized::contains)) {
            OrionBuiltInSpecialists.PEDAGOGY
        } else {
            OrionBuiltInSpecialists.CONVERSATION
        }
        tasks += OrionAgentTask(
            id = "synthesize-response",
            agentId = finalAgent,
            instruction = original,
            dependsOn = dependencies
        )
        return OrionAgentPlan(tasks)
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private val MEMORY_INTENT = listOf(
        "souviens", "rappelle", "memoire", "historique", "notes", "deja dit",
        "deja parle", "ce que je t ai dit", "ma preference", "mes preferences"
    )

    private val PEDAGOGY_INTENT = listOf(
        "apprends moi", "enseigne", "cours de", "lecon", "explique le cours",
        "exercice", "corrige mon", "corriger un exercice", "quiz", "flashcard",
        "fiche de revision", "revision", "resous cet exercice", "methode de resolution"
    )

    private val WATCH_INTENT = listOf(
        "surveille", "surveillance", "veille web", "veille cette page",
        "suis cette page", "alerte moi quand", "alerte des que",
        "suivi automatique", "surveiller les mises a jour", "surveille les mises a jour"
    )

    private val RESEARCH_INTENT = listOf(
        "recherche", "cherche sur internet", "sur le web", "en ligne",
        "actualite", "recent", "source", "verifie les informations",
        "compare les sources", "recherche web"
    )

    private const val MAX_REQUEST_CHARACTERS = 8_192
}
