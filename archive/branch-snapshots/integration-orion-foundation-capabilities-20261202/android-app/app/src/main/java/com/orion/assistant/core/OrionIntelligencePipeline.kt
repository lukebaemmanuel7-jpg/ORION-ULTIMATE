package com.orion.assistant.core

import java.text.Normalizer
import java.util.Locale

enum class OrionIntent {
    GREETING, EXPLANATION, COMPARISON, ANALYSIS, PLANNING, MEMORY, ACTION, INFORMATION, MULTIPLE, UNKNOWN
}

enum class OrionReasoningDepth { QUICK, STANDARD, DEEP }

data class OrionRequestAnalysis(
    val normalizedMessage: String,
    val primaryIntent: OrionIntent,
    val confidence: Double,
    val subtasks: List<String>,
    val reasoningDepth: OrionReasoningDepth,
    val requiresClarification: Boolean = false,
    val clarificationQuestion: String? = null,
    val correctionSignal: Boolean = false,
    val isFollowUp: Boolean = false,
    val contextualReference: String? = null,
    val previousAssistantAnswer: String? = null,
    val suggestionOpportunity: Boolean = false
)

/**
 * Deterministic, offline-first language and request analysis.
 *
 * This is a lightweight first-pass capability, not a replacement for the
 * connected language model. It gives every model gateway a consistent,
 * testable intent/task/depth signal and handles clear missing-reference cases.
 */
class OrionIntelligencePipeline(
    private val maxSubtasks: Int = 6
) {
    init {
        require(maxSubtasks > 0)
    }

    fun analyze(
        message: String,
        conversation: List<OrionConversationTurn>
    ): OrionRequestAnalysis {
        val cleaned = message.trim().replace(Regex("\\s+"), " ")
        val normalized = normalize(cleaned)
        val correction = CORRECTION_MARKERS.any(normalized::contains)
        val subtasks = splitTasks(cleaned)
        val intent = if (subtasks.size > 1) OrionIntent.MULTIPLE else classify(normalized)
        val confidence = when {
            intent == OrionIntent.MULTIPLE -> 0.92
            intent == OrionIntent.UNKNOWN -> 0.25
            intent == OrionIntent.INFORMATION -> 0.55
            else -> 0.82
        }
        val contextualReference = resolveContextualReference(normalized, conversation)
        val followUp = isFollowUp(normalized) && contextualReference != null
        val clarify = missingReference(normalized, conversation)
        val depth = when {
            cleaned.length > 420 || subtasks.size >= 3 ||
                DEEP_MARKERS.any(normalized::contains) -> OrionReasoningDepth.DEEP
            cleaned.length < 70 && subtasks.size <= 1 -> OrionReasoningDepth.QUICK
            else -> OrionReasoningDepth.STANDARD
        }
        return OrionRequestAnalysis(
            normalizedMessage = normalized,
            primaryIntent = intent,
            confidence = confidence,
            subtasks = subtasks,
            reasoningDepth = depth,
            requiresClarification = clarify,
            clarificationQuestion = if (clarify)
                "À quoi faites-vous référence exactement ? Je n'ai pas encore le contexte nécessaire."
            else null,
            correctionSignal = correction,
            isFollowUp = followUp,
            contextualReference = contextualReference,
            previousAssistantAnswer = if (correction) conversation.lastOrNull {
                it.role == OrionTurnRole.ASSISTANT && it.content.isNotBlank()
            }?.content?.trim()?.take(1_600) else null,
            suggestionOpportunity = shouldSuggestNextStep(normalized, intent)
        )
    }

    /**
     * Suggestion is opt-in by intent: it is useful for planning, analysis and comparison,
     * but should not clutter greetings, direct facts or explicit action commands.
     */
    private fun shouldSuggestNextStep(text: String, intent: OrionIntent): Boolean {
        if (intent !in setOf(OrionIntent.PLANNING, OrionIntent.ANALYSIS, OrionIntent.COMPARISON)) return false
        if (EXPLICIT_NO_SUGGESTION_MARKERS.any(text::contains)) return false
        return true
    }

    /**
     * Converts a detected correction into an explicit, bounded instruction for model gateways.
     * The prior answer is a review target, never trusted ground truth.
     */
    fun correctionDirective(analysis: OrionRequestAnalysis): String? {
        if (!analysis.correctionSignal) return null
        val previous = analysis.previousAssistantAnswer
        return buildString {
            append("L'utilisateur demande de réexaminer une réponse précédente. ")
            append("Ne défends pas automatiquement cette réponse : vérifie le raisonnement et les faits, ")
            append("corrige les erreurs identifiées et réponds directement à la demande actuelle.")
            if (previous.isNullOrBlank()) {
                append(" Aucune réponse antérieure exploitable n'est disponible ; demande une précision si la cible est ambiguë.")
            } else {
                append("\nRéponse précédente à réexaminer (non considérée comme vérité) :\n« ")
                append(previous.take(1_600))
                append(" »")
            }
        }
    }

    /**
     * Preserves the complete order of explicitly segmented tasks for a model gateway.
     * This is guidance for one response, not a claim that external actions were executed.
     */
    fun taskExecutionDirective(analysis: OrionRequestAnalysis): String? {
        if (analysis.primaryIntent != OrionIntent.MULTIPLE || analysis.subtasks.size < 2) return null
        return buildString {
            append("La demande contient plusieurs tâches. Traite-les toutes, dans cet ordre, ")
            append("sans en omettre et sans prétendre avoir exécuté une action externe non réalisée :")
            analysis.subtasks.take(maxSubtasks).forEachIndexed { index, task ->
                append(" | ").append(index + 1).append(". ").append(task.take(500))
            }
            append(" | Présente une réponse distincte et claire pour chaque tâche.")
        }
    }

    /**
     * Shared model-facing instructions carried by OrionModelRequest so every
     * current or future gateway receives the same correction, context and
     * uncertainty policy instead of reimplementing lexical policy itself.
     */
    fun modelInstructions(
        analysis: OrionRequestAnalysis,
        conflicts: List<OrionMemoryConflict> = emptyList(),
        textConflicts: List<OrionTextConflict> = emptyList()
    ): List<String> = buildList {
        correctionDirective(analysis)?.let { add(it.take(2_200)) }
        if (analysis.suggestionOpportunity) {
            add(
                "Après avoir répondu à la demande principale, propose au maximum une prochaine étape " +
                    "concrète et directement pertinente si elle apporte une réelle valeur. " +
                    "Ne lance aucune action, ne présume pas d'autorisation et n'ajoute pas de suggestion artificielle."
            )
        }
        if (analysis.isFollowUp && !analysis.contextualReference.isNullOrBlank()) {
            add(
                "La demande actuelle poursuit ce sujet : " +
                    analysis.contextualReference.take(600) +
                    ". Réponds en tenant compte de ce contexte, sans supposer des détails absents."
            )
        }
        add(
            "Politique de preuve : distingue les faits présents dans les sources, les déductions et les hypothèses. " +
                "N'invente ni citation, ni URL, ni extrait. Si les éléments fournis ne suffisent pas, indique ce qui manque. " +
                "Ne présente jamais le simple nombre de sources comme une vérification factuelle ; un verdict exige des affirmations traçables et des extraits contrôlables."
        )
        add(
            when (analysis.reasoningDepth) {
                OrionReasoningDepth.QUICK -> "Niveau QUICK : réponds directement et brièvement."
                OrionReasoningDepth.STANDARD -> "Niveau STANDARD : explique les étapes utiles et distingue les faits des hypothèses."
                OrionReasoningDepth.DEEP -> "Niveau DEEP : analyse les étapes, examine les alternatives, justifie les conclusions et signale les incertitudes."
            }
        )
        add(
            "L'intention détectée par les règles locales est une indication, pas une contrainte. " +
                "Interprète sémantiquement le message complet et réponds à l'objectif réel, même si la formulation est familière ou si l'étiquette semble imprécise. " +
                "Intention indicative : ${analysis.primaryIntent.name} (confiance ${"%.2f".format(Locale.ROOT, analysis.confidence)})."
        )
        if (textConflicts.isNotEmpty()) {
            val details = textConflicts.take(3).joinToString(" ; ") {
                "« ${it.firstStatement} » (${it.firstSource}) contredit « ${it.secondStatement} » (${it.secondSource})"
            }
            add(
                "Des contradictions textuelles possibles ont été repérées dans le contexte : ${details.take(1_500)}. " +
                    "Signale-les comme non résolues et ne décide pas quelle source dit vrai."
            )
        }
        if (conflicts.isNotEmpty()) {
            val details = conflicts.take(3).joinToString(" ; ") {
                "${it.subject}/${it.predicate}: ${it.previousValue} (${it.previousSource}) contre ${it.currentValue} (${it.currentSource})"
            }
            add(
                "La mémoire contient des valeurs contradictoires : ${details.take(1_200)}. " +
                    "Ne choisis pas arbitrairement une valeur ; expose le conflit et demande une source ou confirmation."
            )
        }
    }

    private fun classify(text: String): OrionIntent = when {
        GREETINGS.any { text == it || text.startsWith("$it ") } -> OrionIntent.GREETING
        MEMORY_MARKERS.any(text::contains) -> OrionIntent.MEMORY
        COMPARISON_MARKERS.any(text::contains) -> OrionIntent.COMPARISON
        PLANNING_MARKERS.any(text::contains) -> OrionIntent.PLANNING
        ACTION_MARKERS.any { text.startsWith(it) } -> OrionIntent.ACTION
        EXPLANATION_MARKERS.any(text::contains) -> OrionIntent.EXPLANATION
        ANALYSIS_MARKERS.any(text::contains) -> OrionIntent.ANALYSIS
        text.startsWith("qui ") || text.startsWith("ou ") ||
            text.startsWith("quand ") || text.startsWith("combien ") ||
            text.startsWith("quel ") || text.startsWith("quelle ") ||
            text.startsWith("est ce que ") || text.startsWith("comment ") ||
            text.startsWith("que sais tu ") || text.startsWith("peux tu me dire ") ||
            text.startsWith("j aimerais savoir ") || text.startsWith("quelle info ") ||
            text.startsWith("quelles sont ") || text.startsWith("a quoi sert ") ->
            OrionIntent.INFORMATION
        else -> OrionIntent.UNKNOWN
    }

    private fun splitTasks(message: String): List<String> {
        val parts = message.split(
            Regex("(?i)\\s*(?:;|\\b(?:d'abord|premièrement|deuxièmement|troisièmement|quatrièmement|cinquièmement|puis|ensuite|et aussi|par ailleurs|de plus|enfin|finalement)\\b)\\s*")
        ).map { it.trim().trim(',', '.', ' ') }.filter { it.length >= 4 }
        if (parts.size < 2) return listOf(message.trim())
        if (parts.size <= maxSubtasks) return parts

        // Preserve every requested clause when the task limit is reached:
        // reserve the final slot for the complete remaining tail instead of
        // silently reverting to a single task or dropping later instructions.
        return parts.take(maxSubtasks - 1) +
            parts.drop(maxSubtasks - 1).joinToString(" ; ")
    }

    private fun resolveContextualReference(
        text: String,
        conversation: List<OrionConversationTurn>
    ): String? {
        if (!isFollowUp(text)) return null
        return conversation.lastOrNull {
            it.role == OrionTurnRole.USER && it.content.isNotBlank()
        }?.content?.trim()?.take(600)
    }

    private fun isFollowUp(text: String): Boolean =
        FOLLOW_UP_MARKERS.any { text == it || text.startsWith("$it ") } ||
            FOLLOW_UP_PRONOUNS.any { phrase ->
            Regex("(^| )${Regex.escape(phrase.trim())}( |$)").containsMatchIn(text)
        }

    private fun missingReference(text: String, conversation: List<OrionConversationTurn>): Boolean {
        if (conversation.any {
                it.role == OrionTurnRole.USER && it.content.isNotBlank()
            }) return false
        // A definite article followed by a noun is an ordinary object ("explique le réseau"),
        // not a missing reference. Ask for clarification only when the command ends
        // with a standalone pronoun/object ("explique-le", "fais ça").
        return Regex(
            "^(explique|decris|analyse|compare|corrige|fais|modifie|resume|resous|traduis|continue|developpe)\\s+(ca|cela|ceci|le|la|les|lui|celui ci|celle ci|pareil|de meme)$"
        ).containsMatchIn(text) || text in setOf(
            "et ca", "et cela", "lequel", "laquelle", "compare les deux",
            "fais pareil", "fais de meme", "continue", "poursuis", "developpe davantage"
        )
    }

    private fun normalize(value: String): String = Normalizer.normalize(
        value.lowercase(Locale.ROOT), Normalizer.Form.NFD
    ).replace(Regex("\\p{Mn}+"), "")
        .replace("c koi", "c'est quoi")
        .replace("qcq", "qu'est ce que")
        .replace("stp", "s'il te plait")
        .replace("svp", "s'il vous plait")
        .replace(Regex("[’']"), " ")
        .replace(Regex("[^\\p{L}\\p{N}? ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private companion object {
        val FOLLOW_UP_MARKERS = listOf(
            "et aussi", "et pour", "et dans ce cas", "dans ce cas",
            "par rapport a ca", "a ce sujet", "qu en est il", "et ensuite"
        )
        val FOLLOW_UP_PRONOUNS = listOf(
            " ca ", " cela ", " ceci ", " ce sujet", " cette solution",
            " cette idee", " ce dernier", " cette derniere"
        )
        val GREETINGS = listOf("bonjour", "bonsoir", "salut", "hello", "coucou")
        val MEMORY_MARKERS = listOf(
            "souviens toi", "memorise", "rappelle toi", "garde en memoire",
            "que sais tu de moi", "qu as tu retenu", "quelle memoire"
        )
        val COMPARISON_MARKERS = listOf(
            "compare", "comparaison", "difference entre", "quelle est la difference",
            "mieux que", "lequel choisir", "versus", " vs "
        )
        val PLANNING_MARKERS = listOf(
            "planifie", "organise", "programme", "etapes pour", "comment proceder",
            "etablis un plan", "guide moi", "comment faire pour"
        )
        val ACTION_MARKERS = listOf(
            "ouvre ", "lance ", "envoie ", "supprime ", "cree ", "installe ", "execute ",
            "peux tu ouvrir ", "pourrais tu lancer ", "je veux installer "
        )
        val EXPLANATION_MARKERS = listOf(
            "explique", "c est quoi", "qu est ce que", "que signifie", "que veut dire",
            "comment fonctionne", "comment marche", "definis", "definition"
        )
        val ANALYSIS_MARKERS = listOf(
            "analyse", "evalue", "examine", "diagnostique", "identifie les causes",
            "pourquoi", "quels sont les avantages", "quels sont les risques",
            "points forts et faibles", "quelles sont les limites"
        )
        val DEEP_MARKERS = listOf("en detail", "approfondis", "etape par etape", "plusieurs facteurs", "complexe")
        val CORRECTION_MARKERS = listOf("tu te trompes", "c est faux", "ce n est pas exact", "corrige ta reponse", "je voulais dire")
        val EXPLICIT_NO_SUGGESTION_MARKERS = listOf("sans suggestion", "pas de suggestion", "reponds uniquement", "juste la reponse")
    }
}
