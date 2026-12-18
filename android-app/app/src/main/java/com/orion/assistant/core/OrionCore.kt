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
    val maxOutputCharacters: Int = 12_000,
    val retrievalWarnings: List<String> = emptyList()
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
    INPUT_TOO_LARGE
}

data class OrionAssistantReply(
    val text: String,
    val state: OrionReplyState,
    val provider: String? = null,
    val model: String? = null,
    val references: List<OrionKnowledgeItem> = emptyList(),
    val speakerAgentId: String = "orion",
    val retrievalWarnings: List<String> = emptyList()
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
    private val capabilityRegistry: OrionCapabilityRegistry = OrionCapabilityRegistry(),
    private val masterAgent: OrionMasterAgent? = null,
    private val automationEngine: OrionAutomationEngine = OrionAutomationEngine(),
    private val automationExecutor: OrionAutomationExecutor? = null,
    private val skillFactory: OrionSkillFactory = OrionSkillFactory(),
    private val watchtowerEngine: OrionWatchtowerEngine? = null,
    private val knowledgeGapRecorder: OrionKnowledgeGapRecorder? = null,
    private val learningProgressRepository: OrionLearningProgressRepository? = null,
    private val missionJournal: OrionMissionJournal? = null,
    private val onlineSearchAllowed: () -> Boolean = { false },
    private val agentOrchestrator: OrionAgentOrchestrator? = null,
    private val onAgentTaskQueued: () -> Unit = {},
    private val maxUserMessageCharacters: Int = 8_192
) {
    init {
        require(maxHistoryMessages > 0)
        require(maxCharactersPerMessage > 0)
        require(maxContextCharacters > 0)
        require(retrievalLimit > 0)
        require(maxUserMessageCharacters > 0)
        OrionAutomationCapabilities.register(capabilityRegistry, automationEngine, automationExecutor)
        OrionSkillFactoryCapabilities.register(capabilityRegistry, skillFactory)
        watchtowerEngine?.let { OrionWatchtowerCapabilities.register(capabilityRegistry, it) }
        learningProgressRepository?.let { learning ->
            OrionPedagogyCapabilities.register(
                registry = capabilityRegistry,
                engine = OrionPedagogyEngine(),
                knowledgeRepository = knowledgeRepository,
                progressRepository = learning,
                retrievalLimit = 40
            )
        }
    }

    /** All optional tools are invoked through this CORE-owned permission gate. */
    fun executeCapability(request: OrionCapabilityRequest): OrionCapabilityResult =
        capabilityRegistry.execute(request)

    fun availableCapabilities(): List<OrionCapabilityDescriptor> =
        capabilityRegistry.available()

    /**
     * Persist one bounded specialist task. A task is not executed until the
     * host worker calls executeNextAgentTask off the Android main thread.
     */
    fun enqueueAgentTask(
        id: String,
        teamId: String,
        agentId: String,
        title: String,
        prompt: String
    ): Boolean {
        val accepted = agentOrchestrator?.submit(id, teamId, agentId, title, prompt) ?: false
        if (accepted) runCatching { onAgentTaskQueued() }
        return accepted
    }

    /** Execute at most one queued specialist task; invoke from a worker thread. */
    fun executeNextAgentTask(): OrionAgentExecutionResult? = agentOrchestrator?.runNext()

    /**
     * Queue one bounded lead step for a complex mission.
     * CORE must inspect its result and explicitly decide whether to enqueue
     * another step. The specialist cannot create child tasks or choose successors.
     */
    fun enqueueDelegatedAgentTask(
        id: String,
        teamId: String,
        leadAgentId: String,
        title: String,
        objective: String
    ): Boolean {
        if (objective.isBlank() || objective.length > 12_000) return false
        return enqueueAgentTask(
            id = id,
            teamId = teamId,
            agentId = leadAgentId,
            title = title,
            prompt = objective
        )
    }

    /** Execute a prevalidated task plan through the optional CORE-owned Master Agent. */
    fun orchestrate(
        originalRequest: String,
        plan: OrionAgentPlan
    ): OrionMasterAgentResult? = masterAgent?.execute(
        originalRequest = originalRequest,
        plan = plan,
        checkpointListener = missionJournal?.let { ::persistMissionCheckpoint }
    )

    /**
     * Execute an explicitly durable mission. Unlike conversational specialist
     * dispatch, this API requires a journal and fails before specialist execution
     * when durable checkpoint storage is unavailable.
     */
    private val mcpAdapters = java.util.concurrent.ConcurrentHashMap<String, OrionMcpCapabilityAdapter>()

    /** Register tools only from host-supplied, explicitly approved MCP server definitions. */
    fun registerApprovedMcpServer(
        server: OrionMcpServerDefinition,
        transport: OrionMcpTransport
    ): OrionMcpRegistrationResult {
        if (!server.id.matches(Regex("[a-z][a-z0-9_-]{0,31}"))) {
            return OrionMcpCapabilityAdapter(capabilityRegistry, transport).registerApprovedServer(server)
        }
        val adapter = mcpAdapters.computeIfAbsent(server.id) {
            OrionMcpCapabilityAdapter(capabilityRegistry, transport)
        }
        return adapter.registerApprovedServer(server)
    }

    private val activeMissionTokens =
        java.util.concurrent.ConcurrentHashMap<String, OrionMissionCancellationToken>()

    fun orchestrateMission(
        originalRequest: String,
        plan: OrionAgentPlan,
        missionId: String = java.util.UUID.randomUUID().toString(),
        cancellationToken: OrionMissionCancellationToken = OrionMissionCancellationToken()
    ): OrionMasterAgentResult? {
        val configuredAgent = masterAgent ?: return null
        if (missionJournal == null) {
            return OrionMasterAgentResult(
                success = false,
                taskResults = emptyMap(),
                executionOrder = emptyList(),
                errorCode = "mission_journal_unavailable"
            )
        }
        if (!missionId.matches(Regex("[a-zA-Z0-9_-]{1,64}"))) {
            return OrionMasterAgentResult(false, emptyMap(), emptyList(), "invalid_mission_id")
        }
        if (activeMissionTokens.putIfAbsent(missionId, cancellationToken) != null) {
            return OrionMasterAgentResult(false, emptyMap(), emptyList(), "mission_already_active", missionId = missionId)
        }
        return try {
            configuredAgent.execute(
                originalRequest = originalRequest,
                plan = plan,
                missionId = missionId,
                cancellationToken = cancellationToken,
                checkpointListener = ::persistMissionCheckpoint
            ).also { execution ->
                if (!execution.success) recordKnowledgeGapSignals(execution)
            }
        } finally {
            activeMissionTokens.remove(missionId, cancellationToken)
        }
    }

    /** Request cooperative cancellation of a currently executing durable mission. */
    fun cancelMission(missionId: String): Boolean =
        activeMissionTokens[missionId]?.cancel() ?: false

    /** Build a conservative specialist plan from a natural-language request. */
    fun orchestrateRequest(originalRequest: String): OrionMasterAgentResult? {
        val configuredAgent = masterAgent ?: return null
        val plan = OrionAgentPlanBuilder.build(originalRequest)
        return configuredAgent.execute(
            originalRequest = originalRequest.trim(),
            plan = plan,
            checkpointListener = missionJournal?.let { ::persistMissionCheckpoint }
        ).also { execution ->
            if (!execution.success) recordKnowledgeGapSignals(execution)
        }
    }

    private fun persistMissionCheckpoint(checkpoint: OrionMissionCheckpoint): Boolean {
        // Mission execution is durable by contract: never acknowledge a checkpoint
        // when no journal is configured. The Master Agent then fails closed before
        // invoking a specialist, rather than silently running an unresumable mission.
        return missionJournal?.save(checkpoint) ?: false
    }

    /** Rebuild a validated plan from its durable checkpoint and resume only safe pending work. */
    fun resumeMission(
        missionId: String,
        confirmedTaskIds: Set<String> = emptySet(),
        cancellationToken: OrionMissionCancellationToken = OrionMissionCancellationToken()
    ): OrionMasterAgentResult? {
        val configuredAgent = masterAgent ?: return null
        val journal = missionJournal ?: return null
        val checkpoint = journal.load(missionId) ?: return null
        if (checkpoint.state == OrionMissionState.COMPLETED) {
            if (checkpoint.tasks.any { it.state != OrionMissionTaskState.SUCCESS }) return null
            return OrionMasterAgentResult(
                success = true,
                taskResults = checkpoint.tasks.associate { task ->
                    task.taskId to OrionAgentTaskResult(
                        taskId = task.taskId,
                        agentId = task.agentId,
                        state = if (task.state == OrionMissionTaskState.SUCCESS) OrionAgentTaskState.SUCCESS
                            else OrionAgentTaskState.SKIPPED,
                        content = task.result.orEmpty(),
                        attempts = task.attempts,
                        errorCode = task.errorCode,
                        artifacts = task.artifacts
                    )
                },
                executionOrder = checkpoint.tasks.filter { it.state == OrionMissionTaskState.SUCCESS }.map { it.taskId },
                missionId = checkpoint.missionId
            )
        }
        if (checkpoint.tasks.any { it.instruction.isBlank() }) return null
        val plan = OrionAgentPlan(checkpoint.tasks.map { task ->
            OrionAgentTask(
                id = task.taskId,
                agentId = task.agentId,
                instruction = task.instruction,
                dependsOn = task.dependsOn
            )
        })
        if (activeMissionTokens.putIfAbsent(missionId, cancellationToken) != null) return null
        return try {
            configuredAgent.execute(
                originalRequest = checkpoint.objective,
                plan = plan,
                missionId = checkpoint.missionId,
                checkpointListener = ::persistMissionCheckpoint,
                resumeFrom = checkpoint,
                confirmedTaskIds = confirmedTaskIds,
                cancellationToken = cancellationToken
            ).also { execution ->
                if (!execution.success) recordKnowledgeGapSignals(execution)
            }
        } finally {
            activeMissionTokens.remove(missionId, cancellationToken)
        }
    }

    private fun recordKnowledgeGapSignals(execution: OrionMasterAgentResult) {
        val missionId = execution.missionId ?: return
        execution.taskResults.values.forEach { taskResult ->
            taskResult.knowledgeGap?.let { signal ->
                runCatching {
                    knowledgeGapRecorder?.record(taskResult.agentId, missionId, signal)
                }
            }
        }
    }

    fun respond(
        message: String,
        previousConversation: List<OrionConversationTurn>
    ): OrionAssistantReply {
        // Reject oversized raw input before normalization, retrieval, planning or model routing.
        // Silent truncation could change the user's intent and is therefore avoided.
        if (message.length > maxUserMessageCharacters) {
            return OrionAssistantReply(
                text = "Votre demande dépasse la limite de ${maxUserMessageCharacters} caractères. " +
                    "Divisez-la en plusieurs messages plus courts afin qu'ORION puisse la traiter sans perdre d'informations.",
                state = OrionReplyState.INPUT_TOO_LARGE
            )
        }
        val normalized = message.trim().replace(Regex("\\s+"), " ")
        if (normalized.isEmpty()) {
            return OrionAssistantReply(
                text = "Votre message est vide.",
                state = OrionReplyState.EMPTY_INPUT
            )
        }

        // Explicit specialist requests use the same governed Master Agent that
        // backs the agent console. Ordinary conversation remains on the bounded
        // retrieval/model path below, avoiding duplicate orchestration.
        var unresolvedSpecialistResult: OrionMasterAgentResult? = null
        val configuredMasterAgent = masterAgent
        val specialistPlan = runCatching {
            OrionAgentPlanBuilder.build(normalized)
        }.getOrNull()
        if (
            configuredMasterAgent != null &&
            specialistPlan != null &&
            specialistPlan.tasks.any { it.agentId != OrionBuiltInSpecialists.CONVERSATION }
        ) {
            val specialistResult = runCatching {
                // A one-turn conversational specialist dispatch is not a resumable
                // mission. Keep it transient; durable journaling is mandatory only
                // for the explicit mission orchestration APIs below.
                configuredMasterAgent.execute(
                    normalized,
                    specialistPlan,
                    conversation = boundConversation(previousConversation)
                )
            }.getOrNull()
            if (specialistResult?.success == false) {
                unresolvedSpecialistResult = specialistResult
                val researchWasRequested = specialistPlan.tasks.any {
                    it.agentId == OrionBuiltInSpecialists.SESHAT
                }
                if (researchWasRequested) {
                    // If SESHAT cannot retrieve a source, CORE may still offer a
                    // clearly-labelled general answer. It must never present that
                    // answer as researched or source-verified.
                    // Keep the fallback inside the same CORE-governed orchestration
                    // path. A direct modelGateway call here would bypass task bounds,
                    // specialist outcome validation and the Master Agent's execution policy.
                    val fallbackInstruction = normalized +
                        "\n\nSESHAT n'a pas récupéré de source exploitable. " +
                        "Réponds uniquement de manière générale si tu le peux. " +
                        "Indique explicitement que la réponse n'est pas sourcée. " +
                        "N'invente aucune référence et ne prétends pas qu'une recherche a abouti."
                    val fallbackPlan = OrionAgentPlan(
                        listOf(
                            OrionAgentTask(
                                id = "seshat-fallback",
                                agentId = OrionBuiltInSpecialists.CONVERSATION,
                                instruction = fallbackInstruction
                            )
                        )
                    )
                    val fallback = runCatching {
                        configuredMasterAgent.execute(
                            originalRequest = normalized,
                            plan = fallbackPlan,
                            conversation = boundConversation(previousConversation)
                        )
                    }
                    val fallbackExecution = fallback.getOrNull()
                    val fallbackTask = fallbackExecution?.taskResults?.get("seshat-fallback")
                    val fallbackText = fallbackTask?.content?.trim().orEmpty()
                    if (
                        fallbackExecution?.success == true &&
                        fallbackTask?.state == OrionAgentTaskState.SUCCESS &&
                        fallbackText.isNotEmpty() &&
                        fallbackText.length <= 12_000
                    ) {
                        recordKnowledgeGapSignals(specialistResult)
                        return OrionAssistantReply(
                            text = "Je n'ai pas pu récupérer de source vérifiable. Voici une réponse générale non sourcée :\n\n" +
                                fallbackText,
                            state = OrionReplyState.MODEL_ANSWER,
                            provider = "orion-master-agent",
                            speakerAgentId = "orion"
                        )
                    }
                    recordKnowledgeGapSignals(specialistResult)
                    if (fallback.isFailure || fallbackExecution?.success == false) {
                        return OrionAssistantReply(
                            text = "La recherche SESHAT a échoué et le CORE n'a pas pu valider une réponse générale. Aucune réponse sourcée n'est revendiquée.",
                            state = OrionReplyState.PROVIDER_ERROR,
                            provider = "orion-master-agent"
                        )
                    }
                    return OrionAssistantReply(
                        text = fallbackResponse(normalized),
                        state = OrionReplyState.MODEL_UNAVAILABLE,
                        provider = "orion-master-agent"
                    )
                }
                recordKnowledgeGapSignals(specialistResult)
                return OrionAssistantReply(
                    text = "Le spécialiste ORION sollicité n'a pas pu terminer sa mission. " +
                        "Le CORE n'a pas remplacé son résultat par une réponse générique. " +
                        "Code : ${specialistResult.errorCode ?: "specialist_execution_failed"}.",
                    state = OrionReplyState.PROVIDER_ERROR,
                    provider = "orion-master-agent"
                )
            }
            if (specialistResult == null) {
                return OrionAssistantReply(
                    text = "L'orchestration du spécialiste ORION a échoué avant de produire un résultat vérifiable. Aucune exécution réussie n'est revendiquée.",
                    state = OrionReplyState.PROVIDER_ERROR,
                    provider = "orion-master-agent"
                )
            }
            if (specialistResult.success) {
                val finalTaskId = specialistPlan.tasks.last().id
                val finalTask = specialistResult.taskResults[finalTaskId]
                val finalText = finalTask?.content?.trim().orEmpty()
                if (finalTask?.state == OrionAgentTaskState.SUCCESS && finalText.isNotEmpty()) {
                    val references = specialistResult.taskResults.values
                        .flatMap { it.artifacts }
                        .distinctBy { item ->
                            item.source?.trim()?.lowercase()
                                ?: "${item.title.trim().lowercase()}|${item.content.trim().lowercase()}"
                        }
                    return OrionAssistantReply(
                        text = finalText,
                        state = OrionReplyState.MODEL_ANSWER,
                        provider = "orion-master-agent",
                        references = references,
                        speakerAgentId = finalTask.agentId.takeIf { it != OrionBuiltInSpecialists.CONVERSATION } ?: "orion"
                    )
                }
                return OrionAssistantReply(
                    text = "La mission du spécialiste a été marquée comme réussie, mais son résultat final est vide ou incohérent. Le CORE refuse de présenter cela comme une réponse valide.",
                    state = OrionReplyState.PROVIDER_ERROR,
                    provider = "orion-master-agent"
                )
            }
        }

        // Each request gets an isolated two-stage Master Agent plan. The first
        // specialist retrieves the bounded conversation, encrypted memory and
        // persistent/online knowledge; the second invokes the configured model
        // only after retrieval succeeded. Mutable request state is local to this
        // call, so concurrent conversations cannot exchange context.
        var conversationContext: List<OrionConversationTurn> = emptyList()
        var memories: List<OrionKnowledgeItem> = emptyList()
        var knowledge: List<OrionKnowledgeItem> = emptyList()
        val retrievalWarnings = mutableListOf<String>()
        var modelResult: OrionModelResult? = null
        var providerFailed = false

        val conversationMaster = OrionMasterAgent(
            specialists = mapOf(
                "context-retrieval" to OrionSpecialistAgent {
                    conversationContext = boundConversation(previousConversation)
                    val memorySearch = runCatching {
                        memoryRepository.search(normalized, retrievalLimit)
                    }
                    if (memorySearch.isFailure) {
                        retrievalWarnings += "memory_repository_unavailable"
                    }
                    memories = memorySearch.getOrDefault(emptyList())
                        .mapNotNull(::boundContextItem)
                        .distinctBy(::knowledgeIdentity)
                        .take(retrievalLimit)

                    // Validate and deduplicate local hits before online retrieval.
                    val seenSources = mutableSetOf<String>()
                    val localSearch = runCatching {
                        knowledgeRepository.search(normalized, retrievalLimit)
                    }
                    if (localSearch.isFailure) {
                        retrievalWarnings += "knowledge_repository_unavailable"
                    }
                    val localKnowledge = localSearch.getOrDefault(emptyList())
                        .filter { item ->
                            item.title.isNotBlank() && item.content.isNotBlank() &&
                                seenSources.add(knowledgeIdentity(item))
                        }
                        .take(retrievalLimit)

                    val onlinePolicy = if (localKnowledge.size < retrievalLimit && shouldSearchOnline(normalized)) {
                        runCatching { onlineSearchAllowed() }.also {
                            if (it.isFailure) retrievalWarnings += "online_search_policy_unavailable"
                        }.getOrDefault(false)
                    } else false
                    val onlineKnowledge = if (onlinePolicy) {
                        runCatching {
                            searchProvider.search(normalized, retrievalLimit - localKnowledge.size)
                        }.also {
                            if (it.isFailure) retrievalWarnings += "online_search_provider_unavailable"
                        }.getOrDefault(emptyList())
                    } else emptyList()

                    // Use a fresh set for the merged list: localKnowledge has
                    // already been deduplicated above and must not be filtered out
                    // a second time merely because it was seen during local search.
                    // Validate online provenance before merging so a source-less or
                    // malformed online duplicate cannot suppress a valid local record.
                    // Online-provider hits are required to carry a valid HTTPS
                    // provenance URL. Source-less local records remain supported,
                    // but must never be mistaken for verified online knowledge.
                    val acceptedOnlineKnowledge = onlineKnowledge.filter { item ->
                        isValidHttpsSource(item.source)
                    }
                    val onlineKeys = acceptedOnlineKnowledge.mapTo(mutableSetOf(), ::knowledgeIdentity)
                    val mergedSources = mutableSetOf<String>()
                    knowledge = (localKnowledge + acceptedOnlineKnowledge)
                        .mapNotNull(::boundContextItem)
                        .filter { item -> mergedSources.add(knowledgeIdentity(item)) }
                        .take(retrievalLimit)

                    // Persist only validated online hits that survive deduplication.
                    val persistedKeys = localKnowledge.mapTo(mutableSetOf()) { knowledgeIdentity(it) }
                    knowledge.filter { item ->
                        knowledgeIdentity(item) in onlineKeys && persistedKeys.add(knowledgeIdentity(item))
                    }.forEach { item ->
                        val saved = runCatching { knowledgeRepository.save(item) }
                        if (saved.isFailure) {
                            retrievalWarnings += "knowledge_persistence_failed"
                        }
                    }

                    OrionAgentTaskOutcome(
                        success = true,
                        content = "context_ready;memories=${memories.size};knowledge=${knowledge.size}"
                    )
                },
                "response-generation" to OrionSpecialistAgent { taskContext ->
                    val retrieval = taskContext.dependencyResults["retrieve-context"]
                    if (retrieval?.state != OrionAgentTaskState.SUCCESS) {
                        return@OrionSpecialistAgent OrionAgentTaskOutcome(
                            success = false,
                            content = "",
                            retryable = false
                        )
                    }
                    val request = OrionModelRequest(
                        userMessage = normalized,
                        conversation = conversationContext,
                        memories = memories,
                        knowledge = knowledge,
                        retrievalWarnings = retrievalWarnings.distinct()
                    )
                    try {
                        modelResult = modelGateway.generate(request)
                        OrionAgentTaskOutcome(
                            success = true,
                            content = if (modelResult?.answer.isNullOrBlank()) {
                                "model_unavailable"
                            } else {
                                "model_response_ready"
                            }
                        )
                    } catch (_: Exception) {
                        providerFailed = true
                        OrionAgentTaskOutcome(success = false, content = "", retryable = false)
                    }
                }
            ),
            maxAttempts = 1
        )

        val orchestration = conversationMaster.execute(
            normalized,
            OrionAgentPlan(
                tasks = listOf(
                    OrionAgentTask(
                        id = "retrieve-context",
                        agentId = "context-retrieval",
                        instruction = "Récupérer le contexte conversationnel, la mémoire et les connaissances utiles."
                    ),
                    OrionAgentTask(
                        id = "generate-response",
                        agentId = "response-generation",
                        instruction = "Produire la réponse à partir du contexte validé.",
                        dependsOn = setOf("retrieve-context")
                    )
                )
            )
        )

        if (!orchestration.success) {
            unresolvedSpecialistResult?.let(::recordKnowledgeGapSignals)
            return OrionAssistantReply(
                text = if (providerFailed) {
                    "Le moteur d'intelligence ORION a rencontré une erreur. Votre demande n'a pas été traitée par un modèle."
                } else {
                    "L'orchestration conversationnelle ORION n'a pas pu terminer les étapes requises."
                },
                state = OrionReplyState.PROVIDER_ERROR,
                references = knowledge,
                retrievalWarnings = retrievalWarnings.distinct()
            )
        }

        val result = modelResult
        if (result == null || result.answer.isBlank()) {
            unresolvedSpecialistResult?.let(::recordKnowledgeGapSignals)
            return OrionAssistantReply(
                text = fallbackResponse(normalized),
                state = OrionReplyState.MODEL_UNAVAILABLE,
                references = knowledge,
                retrievalWarnings = retrievalWarnings.distinct()
            )
        }

        return OrionAssistantReply(
            text = result.answer.trim().take(12_000),
            state = OrionReplyState.MODEL_ANSWER,
            provider = result.provider,
            model = result.model,
            references = knowledge,
            retrievalWarnings = retrievalWarnings.distinct()
        )
    }

    private fun boundConversation(
        turns: List<OrionConversationTurn>
    ): List<OrionConversationTurn> {
        val selected = turns.takeLast(maxHistoryMessages)
        var remaining = maxContextCharacters
        val bounded = mutableListOf<OrionConversationTurn>()

        // Share the global budget across the retained turns in chronological
        // order. This prevents a single newest message from consuming the
        // entire context window and keeps the conversation sequence intact.
        selected.forEachIndexed { index, turn ->
            val turnsLeft = selected.size - index
            if (remaining <= 0) return@forEachIndexed
            val fairShare = (remaining + turnsLeft - 1) / turnsLeft
            val content = turn.content.trim()
                .take(maxCharactersPerMessage)
                .take(fairShare)
            if (content.isNotEmpty()) {
                bounded += turn.copy(content = content)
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

    /**
     * Bounds untrusted repository/provider content before it enters the model
     * context. A source URL is metadata, never proof that the content is true.
     */
    private fun boundContextItem(item: OrionKnowledgeItem): OrionKnowledgeItem? {
        val title = item.title.trim().take(300)
        val content = item.content.trim().take(4_000)
        val source = item.source?.trim()?.take(2_000)
        if (title.isBlank() || content.isBlank()) return null
        return OrionKnowledgeItem(title, content, source)
    }

    private fun isValidHttpsSource(source: String?): Boolean {
        if (source.isNullOrBlank()) return false
        val uri = runCatching { java.net.URI(source.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            uri.rawUserInfo != null || uri.isOpaque
        ) return false
        val host = uri.host?.trimEnd('.')?.lowercase() ?: return false
        if (host.isBlank() || '.' !in host ||
            host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith(".local") || host.endsWith(".internal") ||
            host.contains(':') || host.startsWith("[") ||
            host.split(".").let { parts ->
                parts.size == 4 && parts.all { part ->
                    part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) &&
                        part.toIntOrNull()?.let { it in 0..255 } == true
                }
            }
        ) return false
        return true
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
