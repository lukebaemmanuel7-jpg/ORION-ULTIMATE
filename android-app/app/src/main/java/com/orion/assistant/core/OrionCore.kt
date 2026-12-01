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

data class OrionModelRequest(
    val userMessage: String,
    val conversation: List<OrionConversationTurn>,
    val memories: List<OrionKnowledgeItem>,
    val knowledge: List<OrionKnowledgeItem>,
    val languageHint: String = "fr",
    val maxOutputCharacters: Int = 12_000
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
    EMPTY_INPUT
}

data class OrionAssistantReply(
    val text: String,
    val state: OrionReplyState,
    val provider: String? = null,
    val model: String? = null,
    val references: List<OrionKnowledgeItem> = emptyList()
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
    private val searchProvider: OrionSearchProvider = EmptyOrionSearchProvider
) {
    init {
        require(maxHistoryMessages > 0)
        require(maxCharactersPerMessage > 0)
        require(maxContextCharacters > 0)
        require(retrievalLimit > 0)
    }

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
        val memories = runCatching {
            memoryRepository.search(normalized, retrievalLimit).take(retrievalLimit)
        }.getOrDefault(emptyList())
        val localKnowledge = runCatching {
            knowledgeRepository.search(normalized, retrievalLimit).take(retrievalLimit)
        }.getOrDefault(emptyList())
        val onlineKnowledge = if (localKnowledge.size < retrievalLimit && shouldSearchOnline(normalized)) {
            runCatching {
                searchProvider.search(normalized, retrievalLimit - localKnowledge.size)
            }.getOrDefault(emptyList())
        } else emptyList()
        onlineKnowledge.forEach { item ->
            runCatching { knowledgeRepository.save(item) }
        }
        val seenSources = mutableSetOf<String>()
        val knowledge = (localKnowledge + onlineKnowledge)
            .filter { item ->
                val key = item.source?.trim()?.lowercase()
                    ?: "${item.title.trim().lowercase()}|${item.content.trim().lowercase()}"
                seenSources.add(key)
            }
            .take(retrievalLimit)

        val request = OrionModelRequest(
            userMessage = normalized,
            conversation = context,
            memories = memories,
            knowledge = knowledge
        )

        val result = try {
            modelGateway.generate(request)
        } catch (_: Exception) {
            return OrionAssistantReply(
                text = "Le moteur d'intelligence ORION a rencontré une erreur. Votre demande n'a pas été traitée par un modèle.",
                state = OrionReplyState.PROVIDER_ERROR,
                references = knowledge
            )
        }

        if (result == null || result.answer.isBlank()) {
            return OrionAssistantReply(
                text = fallbackResponse(normalized),
                state = OrionReplyState.MODEL_UNAVAILABLE,
                references = knowledge
            )
        }

        return OrionAssistantReply(
            text = result.answer.trim().take(12_000),
            state = OrionReplyState.MODEL_ANSWER,
            provider = result.provider,
            model = result.model,
            references = knowledge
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
