package com.orion.assistant.core

/**
 * Central conversation pipeline for ORION.
 *
 * Providers are ports: the CORE owns orchestration and context policy while
 * local models, remote providers, memory and knowledge stores remain replaceable.
 * No provider is assumed operational until an implementation is connected.
 */
enum class OrionTurnRole { USER, ASSISTANT }

data class OrionConversationTurn(
    val role: OrionTurnRole,
    val content: String
)

data class OrionKnowledgeItem(
    val title: String,
    val content: String,
    val source: String? = null
)

data class OrionMemoryConflict(
    val subject: String,
    val predicate: String,
    val previousValue: String,
    val currentValue: String,
    val previousSource: String,
    val currentSource: String
)

interface OrionConflictAwareMemoryRepository : OrionMemoryRepository {
    /** Returns only conflicts relevant to the current query, already bounded by the adapter. */
    fun findConflicts(query: String, limit: Int): List<OrionMemoryConflict>
}

data class OrionModelRequest(
    val userMessage: String,
    val conversation: List<OrionConversationTurn>,
    val memories: List<OrionKnowledgeItem>,
    val knowledge: List<OrionKnowledgeItem>,
    val languageHint: String = "fr",
    val maxOutputCharacters: Int = 12_000,
    val analysis: OrionRequestAnalysis? = null,
    val memoryConflicts: List<OrionMemoryConflict> = emptyList(),
    val instructions: List<String> = emptyList(),
    val textConflicts: List<OrionTextConflict> = emptyList()
)

data class OrionModelResult(
    val answer: String,
    val provider: String,
    val model: String? = null
)

enum class OrionReplyState {
    MODEL_ANSWER,
    MODEL_UNAVAILABLE,
    PROVIDER_ERROR,
    EMPTY_INPUT,
    CLARIFICATION_REQUIRED
}

data class OrionSourceCoverage(
    val sourceCount: Int,
    val distinctPublisherHosts: Int,
    val claimLevelVerdictAvailable: Boolean = false,
    val note: String = "Les références sont recensées, mais aucune affirmation n'a été extraite et vérifiée automatiquement."
)

data class OrionAssistantReply(
    val text: String,
    val state: OrionReplyState,
    val provider: String? = null,
    val model: String? = null,
    val references: List<OrionKnowledgeItem> = emptyList(),
    val sourceCoverage: OrionSourceCoverage? = null
)

interface OrionModelGateway {
    /** Returns null only when no model/provider is currently available. */
    fun generate(request: OrionModelRequest): OrionModelResult?
}

interface OrionMemoryRepository {
    fun search(query: String, limit: Int): List<OrionKnowledgeItem>
}

interface OrionKnowledgeRepository {
    fun search(query: String, limit: Int): List<OrionKnowledgeItem>
    /** Persist an approved/relevant acquired item; read-only adapters may keep the default. */
    fun save(item: OrionKnowledgeItem): Boolean = false
}

/** Optional online search port. Providers must return source URLs in each hit. */
interface OrionSearchProvider {
    fun search(query: String, limit: Int): List<OrionKnowledgeItem>
}

object EmptyOrionSearchProvider : OrionSearchProvider {
    override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
}

object EmptyOrionMemoryRepository : OrionMemoryRepository {
    override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
}

object EmptyOrionKnowledgeRepository : OrionKnowledgeRepository {
    override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
}

object UnavailableOrionModelGateway : OrionModelGateway {
    override fun generate(request: OrionModelRequest): OrionModelResult? = null
}

class OrionCore(
    private val modelGateway: OrionModelGateway,
    private val memoryRepository: OrionMemoryRepository = EmptyOrionMemoryRepository,
    private val knowledgeRepository: OrionKnowledgeRepository = EmptyOrionKnowledgeRepository,
    private val maxHistoryMessages: Int = 24,
    private val maxCharactersPerMessage: Int = 1_600,
    private val maxContextCharacters: Int = 8_000,
    private val retrievalLimit: Int = 5,
    private val searchProvider: OrionSearchProvider = EmptyOrionSearchProvider,
    private val claimReview: OrionIndependentClaimReview? = null,
    private val capabilityRegistry: OrionCapabilityRegistry = OrionCapabilityRegistry(),
    private val intelligencePipeline: OrionIntelligencePipeline = OrionIntelligencePipeline()
) {
    init {
        require(maxHistoryMessages > 0)
        require(maxCharactersPerMessage > 0)
        require(maxContextCharacters > 0)
        require(retrievalLimit > 0)
    }

    /** Extract bounded, source-linked candidate propositions; candidates are not verified facts. */
    fun extractWebClaimCandidates(sources: List<OrionKnowledgeItem>): List<OrionWebClaimCandidate> =
        OrionWebClaimExtractor.extract(sources)

    /** Claim assessment is exposed through CORE; only explicit, traceable claims may be assessed. */
    fun assessEvidence(claims: List<OrionEvidenceClaim>): OrionEvidenceAssessment =
        OrionEvidenceVerifier.assess(claims)

    /** All optional tools are invoked through this CORE-owned permission gate. */
    fun executeCapability(request: OrionCapabilityRequest): OrionCapabilityResult =
        capabilityRegistry.execute(request)

    fun availableCapabilities(): List<OrionCapabilityDescriptor> =
        capabilityRegistry.available()

    fun respond(
        message: String,
        previousConversation: List<OrionConversationTurn>
    ): OrionAssistantReply {
        val normalized = message.trim().replace(Regex("\\s+"), " ")
        if (normalized.isEmpty()) {
            return OrionAssistantReply(
                text = "Votre message est vide.",
                state = OrionReplyState.EMPTY_INPUT
            )
        }

        val context = boundConversation(previousConversation)
        val analysis = intelligencePipeline.analyze(normalized, context)
        if (analysis.requiresClarification) {
            return OrionAssistantReply(
                text = analysis.clarificationQuestion
                    ?: "Pouvez-vous préciser votre demande ?",
                state = OrionReplyState.CLARIFICATION_REQUIRED
            )
        }
        val memories = runCatching {
            memoryRepository.search(normalized, retrievalLimit).take(retrievalLimit)
        }.getOrDefault(emptyList())
        // Surface only conflicts selected by the memory adapter as relevant to this query.
        // A plain repository remains fully compatible and contributes no conflict metadata.
        val memoryConflicts = runCatching {
            (memoryRepository as? OrionConflictAwareMemoryRepository)
                ?.findConflicts(normalized, retrievalLimit).orEmpty().take(retrievalLimit)
        }.getOrDefault(emptyList())
        // Validate and deduplicate local hits first. Counting raw hits here
        // would let invalid/duplicate records suppress useful online retrieval.
        val seenSources = mutableSetOf<String>()
        val localKnowledge = runCatching {
            knowledgeRepository.search(normalized, retrievalLimit)
        }.getOrDefault(emptyList())
            .filter { item ->
                item.title.isNotBlank() && item.content.isNotBlank() &&
                    seenSources.add(knowledgeIdentity(item))
            }
            .take(retrievalLimit)

        val onlineKnowledge = if (localKnowledge.size < retrievalLimit && shouldSearchOnline(normalized)) {
            runCatching {
                searchProvider.search(normalized, retrievalLimit - localKnowledge.size)
            }.getOrDefault(emptyList())
        } else emptyList()

        // Local items have already been admitted into seenSources above.
        // Deduplicate only online additions against that set; filtering the
        // combined list again would discard every local knowledge result.
        val knowledge = (
            localKnowledge + onlineKnowledge.filter { item ->
                item.title.isNotBlank() && item.content.isNotBlank() &&
                    seenSources.add(knowledgeIdentity(item))
            }
        ).take(retrievalLimit)

        // Persist only online items that survived validation, deduplication and
        // the shared retrieval limit. Local repository hits are never re-saved.
        val persistedKeys = localKnowledge.mapTo(mutableSetOf()) { knowledgeIdentity(it) }
        knowledge.filter { item ->
            item in onlineKnowledge && persistedKeys.add(knowledgeIdentity(item))
        }.forEach { item ->
            runCatching { knowledgeRepository.save(item) }
        }

        // Review a small number of source-linked web claims independently before
        // asking the answer model to synthesize them. If adapters fail, the review
        // remains unavailable rather than manufacturing a verdict.
        val claimReviewResults = if (onlineKnowledge.isNotEmpty()) runCatching {
            val candidates = OrionWebClaimExtractor.extract(onlineKnowledge, maxCandidates = 3)
            claimReview?.review(candidates).orEmpty()
        }.getOrDefault(emptyList()) else emptyList()

        val textEvidence = buildList {
            memories.forEach { item ->
                add(OrionTextEvidence(item.content, "mémoire : ${item.title}"))
            }
            knowledge.forEach { item ->
                add(OrionTextEvidence(item.content, item.source ?: "connaissance : ${item.title}"))
            }
            context.forEach { turn ->
                add(
                    OrionTextEvidence(
                        turn.content,
                        if (turn.role == OrionTurnRole.USER) "conversation : utilisateur"
                        else "conversation : assistant"
                    )
                )
            }
        }
        val textConflicts = OrionTextConflictDetector.detect(textEvidence)

        val request = OrionModelRequest(
            userMessage = normalized,
            conversation = context,
            memories = memories,
            knowledge = knowledge,
            analysis = analysis,
            memoryConflicts = memoryConflicts,
            instructions = intelligencePipeline.modelInstructions(analysis, memoryConflicts, textConflicts) +
                claimReviewResults.take(3).map { reviewed ->
                    "REVUE INDÉPENDANTE DE L'AFFIRMATION « ${reviewed.proposition.take(500)} » : " +
                        "verdict=${reviewed.assessment.verdict}, sources=${reviewed.assessment.sourceCount}, " +
                        "soutiens indépendants=${reviewed.assessment.independentSupporters}, " +
                        "oppositions indépendantes=${reviewed.assessment.independentOpponents}. " +
                        reviewed.assessment.explanation +
                        " Présente cette évaluation avec prudence et ne transforme pas un verdict insuffisant en fait établi."
                },
            textConflicts = textConflicts
        )

        val multiTaskExecution = if (
            analysis.primaryIntent == OrionIntent.MULTIPLE && analysis.subtasks.size >= 2
        ) {
            OrionMultiTaskOrchestrator(modelGateway, intelligencePipeline).execute(request)
        } else null

        if (multiTaskExecution != null && multiTaskExecution.completedCount == 0) {
            val providerFailed = multiTaskExecution.failedCount > 0 &&
                multiTaskExecution.providerErrorCount > 0
            return OrionAssistantReply(
                text = withConflictDisclosure(
                    if (providerFailed) {
                        "Le moteur d'intelligence ORION a rencontré une erreur pendant l'exécution des sous-tâches. Aucune réponse exploitable n'a été produite."
                    } else {
                        "Aucun modèle d'intelligence n'est actuellement disponible pour traiter les sous-tâches."
                    },
                    memoryConflicts,
                    textConflicts
                ),
                state = if (providerFailed) OrionReplyState.PROVIDER_ERROR else OrionReplyState.MODEL_UNAVAILABLE,
                references = knowledge,
                sourceCoverage = sourceCoverage(knowledge, claimReviewResults.isNotEmpty())
            )
        }

        val result = if (multiTaskExecution != null) {
            OrionModelResult(
                answer = multiTaskExecution.render(),
                provider = "ORION CORE — exécution séquentielle multi-tâches",
                model = multiTaskExecution.modelsUsed.takeIf { it.isNotEmpty() }?.joinToString(", ")
            )
        } else try {
            modelGateway.generate(request)
        } catch (_: Exception) {
            return OrionAssistantReply(
                text = withConflictDisclosure("Le moteur d'intelligence ORION a rencontré une erreur. Votre demande n'a pas été traitée par un modèle.", memoryConflicts, textConflicts),
                state = OrionReplyState.PROVIDER_ERROR,
                references = knowledge,
                sourceCoverage = sourceCoverage(knowledge, claimReviewResults.isNotEmpty())
            )
        }

        if (result == null || result.answer.isBlank()) {
            return OrionAssistantReply(
                text = withConflictDisclosure(fallbackResponse(normalized), memoryConflicts, textConflicts),
                state = OrionReplyState.MODEL_UNAVAILABLE,
                references = knowledge,
                sourceCoverage = sourceCoverage(knowledge, claimReviewResults.isNotEmpty())
            )
        }

        val initiativeSuggestions = OrionInitiativeSuggestionEngine().suggest(
            userMessage = normalized,
            answer = result.answer,
            hasWebEvidence = onlineKnowledge.isNotEmpty(),
            hasMemoryConflicts = memoryConflicts.isNotEmpty(),
            hasTextConflicts = textConflicts.isNotEmpty()
        )
        return OrionAssistantReply(
            text = appendInitiativeSuggestions(
                appendClaimReviewDisclosure(
                    withConflictDisclosure(result.answer.trim(), memoryConflicts, textConflicts),
                    claimReviewResults
                ),
                initiativeSuggestions
            ).take(12_000),
            state = OrionReplyState.MODEL_ANSWER,
            provider = result.provider,
            model = result.model,
            references = knowledge,
            sourceCoverage = sourceCoverage(knowledge, claimReviewResults.isNotEmpty())
        )
    }

    /**
     * Never let a model silently collapse conflicting stored facts into one asserted value.
     * The CORE always discloses the conflict; resolving which value is current remains explicit.
     */
    private fun withConflictDisclosure(
        answer: String,
        conflicts: List<OrionMemoryConflict>,
        textConflicts: List<OrionTextConflict> = emptyList()
    ): String {
        if (conflicts.isEmpty() && textConflicts.isEmpty()) return answer
        val memoryDetails = conflicts.take(3).joinToString("\n") { conflict ->
            "- ${conflict.subject} / ${conflict.predicate} : « ${conflict.previousValue} » (source : ${conflict.previousSource}) ; « ${conflict.currentValue} » (source : ${conflict.currentSource})."
        }
        val textDetails = textConflicts.take(3).joinToString("\n") { conflict ->
            "- « ${conflict.firstStatement} » (${conflict.firstSource}) ; « ${conflict.secondStatement} » (${conflict.secondSource})."
        }
        val sections = listOfNotNull(
            memoryDetails.takeIf { it.isNotBlank() }?.let { "Conflits de mémoire :\n$it" },
            textDetails.takeIf { it.isNotBlank() }?.let { "Contradictions textuelles possibles :\n$it" }
        ).joinToString("\n")
        return "Attention : ORION a repéré des informations contradictoires ou potentiellement contradictoires. Aucune valeur ne doit être considérée comme confirmée sans vérification.\n$sections\n\n$answer"
    }

    private fun appendInitiativeSuggestions(answer: String, suggestions: List<String>): String {
        if (suggestions.isEmpty()) return answer
        val newline = 10.toChar().toString()
        return answer + newline + newline + "Prochaine(s) étape(s) possible(s) :" + newline +
            suggestions.joinToString(newline) { "- $it" }
    }
    private fun appendClaimReviewDisclosure(
        answer: String,
        reviews: List<OrionClaimReviewResult>
    ): String {
        if (reviews.isEmpty()) return answer
        val newline = 10.toChar().toString()
        val summary = reviews.take(3).joinToString(newline) { review ->
            "- « ${review.proposition.take(240)} » : ${review.assessment.verdict} " +
                "(${review.assessment.sourceCount} source(s), " +
                "${review.assessment.independentSupporters} soutien(s), " +
                "${review.assessment.independentOpponents} opposition(s)). " +
                review.assessment.explanation
        }
        return answer + newline + newline + "Évaluation des affirmations consultées (revue automatique, non preuve absolue) :" + newline + summary
    }
    private fun sourceCoverage(items: List<OrionKnowledgeItem>, claimLevelReviewed: Boolean = false): OrionSourceCoverage {
        val hosts = items.mapNotNull { item ->
            runCatching {
                java.net.URI(item.source ?: return@runCatching null).host?.lowercase()
            }.getOrNull()
        }.toSet()
        return OrionSourceCoverage(
            sourceCount = items.count { !it.source.isNullOrBlank() },
            distinctPublisherHosts = hosts.size,
            claimLevelVerdictAvailable = claimLevelReviewed,
            note = if (claimLevelReviewed)
                "Une revue sémantique distincte a été tentée pour les affirmations extraites ; chaque verdict reste limité aux sources récupérées."
            else "Les références sont recensées, mais aucune affirmation n'a pu être revue automatiquement."
        )
    }

    private fun boundConversation(
        turns: List<OrionConversationTurn>
    ): List<OrionConversationTurn> {
        val selected = turns.takeLast(maxHistoryMessages)
        var remaining = maxContextCharacters
        val bounded = mutableListOf<OrionConversationTurn>()

        for (turn in selected.asReversed()) {
            if (remaining <= 0) break
            val content = turn.content.trim().take(maxCharactersPerMessage).take(remaining)
            if (content.isNotEmpty()) {
                bounded.add(0, turn.copy(content = content))
                remaining -= content.length
            }
        }
        return bounded.toList()
    }

    /**
     * Stable identity for retrieved knowledge. HTTP(S) source URLs are
     * normalized so fragments, host casing and default ports do not create
     * duplicate records. Items without URLs fall back to normalized content.
     */
    private fun knowledgeIdentity(item: OrionKnowledgeItem): String {
        val source = item.source?.trim().orEmpty()
        if (source.isNotEmpty()) {
            val normalizedUrl = runCatching {
                val uri = java.net.URI(source).normalize()
                val scheme = uri.scheme?.lowercase()
                val host = uri.host?.lowercase()
                if ((scheme == "http" || scheme == "https") && host != null) {
                    val port = when {
                        scheme == "http" && uri.port == 80 -> -1
                        scheme == "https" && uri.port == 443 -> -1
                        else -> uri.port
                    }
                    java.net.URI(
                        scheme, uri.userInfo, host, port,
                        uri.path?.trimEnd('/').ifNullOrRoot(),
                        uri.query, null
                    ).toASCIIString()
                } else {
                    source.lowercase().replace(Regex("\\s+"), " ")
                }
            }.getOrDefault(source.lowercase().replace(Regex("\\s+"), " "))
            return "source:$normalizedUrl"
        }
        val title = item.title.trim().lowercase().replace(Regex("\\s+"), " ")
        val content = item.content.trim().lowercase().replace(Regex("\\s+"), " ")
        return "content:$title|$content"
    }

    private fun String?.ifNullOrRoot(): String? =
        this?.takeIf { it.isNotEmpty() && it != "/" }

    private fun shouldSearchOnline(message: String): Boolean =
        message.length >= 6 && !Regex("^(bonjour|bonsoir|salut|merci|ok|d'accord|ça va)[.!? ]*$", RegexOption.IGNORE_CASE).matches(message)

    private fun fallbackResponse(message: String): String {
        return when {
            message.contains("bonjour", ignoreCase = true) ||
                message.contains("bonsoir", ignoreCase = true) ->
                "Bonjour. Je suis ORION. Mon orchestrateur conversationnel est actif, mais aucun modèle d'intelligence n'est actuellement connecté."

            else ->
                "J'ai reçu votre demande. Le CORE ORION peut préparer le contexte et consulter ses dépôts, mais aucun modèle d'intelligence n'est actuellement connecté pour produire une réponse complète."
        }
    }
}
