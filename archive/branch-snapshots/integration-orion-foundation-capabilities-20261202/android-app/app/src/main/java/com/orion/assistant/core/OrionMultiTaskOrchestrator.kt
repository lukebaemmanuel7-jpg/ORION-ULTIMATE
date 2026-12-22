package com.orion.assistant.core

/**
 * Executes explicitly segmented user tasks as independent model calls.
 *
 * Calls are sequential: each successful result is added to the bounded
 * conversation supplied to the next task. This enables simple dependencies
 * while keeping each task's prompt and outcome separately observable.
 */
internal class OrionMultiTaskOrchestrator(
    private val gateway: OrionModelGateway,
    private val pipeline: OrionIntelligencePipeline,
    private val maxTasks: Int = 6,
    private val maxContextCharacters: Int = 6_000
) {
    init {
        require(maxTasks > 0)
        require(maxContextCharacters > 0)
    }

    fun execute(request: OrionModelRequest): OrionMultiTaskExecution {
        val tasks = request.analysis?.subtasks.orEmpty().take(maxTasks)
        if (tasks.size < 2) return OrionMultiTaskExecution(emptyList())

        var context = request.conversation
        val outcomes = mutableListOf<OrionSubtaskOutcome>()

        tasks.forEachIndexed { index, task ->
            val taskAnalysis = pipeline.analyze(task, context)
            val taskRequest = request.copy(
                userMessage = task,
                conversation = context,
                analysis = taskAnalysis,
                instructions = (request.instructions + pipeline.modelInstructions(taskAnalysis, request.memoryConflicts, request.textConflicts)).distinct().take(12)
            )
            val attempt = try {
                gateway.generate(taskRequest)
            } catch (_: Exception) {
                outcomes += OrionSubtaskOutcome(
                    index = index + 1,
                    task = task,
                    answer = null,
                    failure = OrionSubtaskFailure.PROVIDER_ERROR
                )
                null
            }

            if (attempt != null && attempt.answer.isNotBlank()) {
                val answer = attempt.answer.trim().take(4_000)
                outcomes += OrionSubtaskOutcome(
                    index = index + 1,
                    task = task,
                    answer = answer,
                    provider = attempt.provider,
                    model = attempt.model
                )
                context = boundContext(
                    context + OrionConversationTurn(OrionTurnRole.USER, task.take(1_000)) +
                        OrionConversationTurn(
                            OrionTurnRole.ASSISTANT,
                            "Résultat de la sous-tâche ${index + 1} : $answer"
                        )
                )
            } else if (outcomes.size == index || outcomes.lastOrNull()?.index != index + 1) {
                outcomes += OrionSubtaskOutcome(
                    index = index + 1,
                    task = task,
                    answer = null,
                    failure = OrionSubtaskFailure.MODEL_UNAVAILABLE
                )
            }
        }
        val reviewAttempted = outcomes.any { !it.answer.isNullOrBlank() }
        val reviewRequest = if (reviewAttempted) {
            val reviewAnalysis = pipeline.analyze(
                "Vérifie la cohérence interne des réponses précédentes",
                context
            )
            request.copy(
                userMessage = buildString {
                    append("Effectue une revue de cohérence interne des sous-tâches ci-dessous. ")
                    append("Repère uniquement les contradictions, omissions ou dépendances non satisfaites. ")
                    append("Ne réécris pas les réponses et ne prétends pas vérifier les faits externes. ")
                    append("Si aucune incohérence n'apparaît, indique-le explicitement.\n\n")
                    append(OrionMultiTaskExecution(outcomes).render().take(5_000))
                },
                conversation = boundContext(context),
                analysis = reviewAnalysis,
                instructions = listOf(
                    "Tu effectues une revue interne des réponses d'un même modèle. Ce n'est pas une vérification factuelle indépendante.",
                    "N'invente pas de contradiction. Distingue contradiction réelle, information manquante et incertitude.",
                    "Ne remplace ni ne corrige silencieusement les réponses initiales ; formule uniquement un rapport de cohérence."
                )
            )
        } else null
        val reviewResult = reviewRequest?.let { review ->
            runCatching { gateway.generate(review) }.getOrNull()
                ?.takeIf { it.answer.isNotBlank() }
        }
        return OrionMultiTaskExecution(
            outcomes = outcomes,
            consistencyReview = reviewResult?.answer?.trim()?.take(2_500),
            consistencyReviewAttempted = reviewAttempted,
            consistencyReviewModel = reviewResult?.model
        )
    }

    private fun boundContext(turns: List<OrionConversationTurn>): List<OrionConversationTurn> {
        var remaining = maxContextCharacters
        val bounded = mutableListOf<OrionConversationTurn>()
        for (turn in turns.asReversed()) {
            if (remaining <= 0) break
            val content = turn.content.take(remaining)
            if (content.isNotBlank()) {
                bounded.add(0, turn.copy(content = content))
                remaining -= content.length
            }
        }
        return bounded
    }
}

internal enum class OrionSubtaskFailure { MODEL_UNAVAILABLE, PROVIDER_ERROR }

internal data class OrionSubtaskOutcome(
    val index: Int,
    val task: String,
    val answer: String?,
    val provider: String? = null,
    val model: String? = null,
    val failure: OrionSubtaskFailure? = null
)

internal data class OrionMultiTaskExecution(
    val outcomes: List<OrionSubtaskOutcome>,
    val consistencyReview: String? = null,
    val consistencyReviewAttempted: Boolean = false,
    val consistencyReviewModel: String? = null
) {
    val completedCount: Int get() = outcomes.count { !it.answer.isNullOrBlank() }
    val failedCount: Int get() = outcomes.size - completedCount
    val providerErrorCount: Int get() =
        outcomes.count { it.failure == OrionSubtaskFailure.PROVIDER_ERROR }
    val modelsUsed: List<String> get() = (outcomes.mapNotNull { it.model } + listOfNotNull(consistencyReviewModel)).distinct()

    fun render(): String = outcomes.joinToString("\n\n") { outcome ->
        val heading = "${outcome.index}. ${outcome.task}"
        val body = outcome.answer ?: when (outcome.failure) {
            OrionSubtaskFailure.PROVIDER_ERROR ->
                "Non exécutée : le fournisseur d'intelligence a rencontré une erreur."
            else ->
                "Non exécutée : aucun modèle n'a fourni de réponse exploitable."
        }
        "$heading\n$body"
    } + if (consistencyReviewAttempted) {
        "\n\nContrôle de cohérence interne (avis du modèle, non vérification factuelle) :\n" +
            (consistencyReview ?: "Non réalisé : le modèle n'a pas fourni de revue exploitable.")
    } else ""
}
