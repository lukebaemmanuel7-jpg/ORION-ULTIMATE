package com.orion.assistant.core

import android.content.Context
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Point d'entree unique du cerveau ORION.
 * L'interface et VoiceService passent par cette instance afin de partager
 * le même modèle natif, la même mémoire et le même circuit de réponse.
 */
class OrionCore private constructor(context: Context) {
    companion object {
        @Volatile private var instance: OrionCore? = null

        fun get(context: Context): OrionCore = instance ?: synchronized(this) {
            instance ?: OrionCore(context.applicationContext).also { instance = it }
        }
    }

    private val appContext = context.applicationContext
    /** Shared access point for platform engines 23–33; adapters remain explicit and opt-in. */
    val platformEngines = OrionPlatformEngineHub()
    val memory = NativeOrionEngine(appContext)
    private val skillRuntime: AndroidOrionSkillRuntime by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidOrionSkillRuntime(appContext, this)
    }

    /** Public typed entry point for UI, voice and future automation adapters. */
    fun requestSkill(skillId: String, arguments: Map<String, String> = emptyMap()): String =
        skillRuntime.request(skillId, arguments)

    fun resolveSkillConfirmation(phrase: String): String = skillRuntime.confirm(phrase)
    fun cancelPendingSkill() = skillRuntime.cancel()
    fun setSelectedSkillDocument(extraction: OrionDocumentExtraction?) = skillRuntime.setSelectedDocument(extraction)
    fun skillDefinitions(): List<OrionSkillDefinition> = skillRuntime.skillDefinitions()
    fun isSkillGranted(skillId: String): Boolean = skillRuntime.isSkillGranted(skillId)
    fun skillHistory(limit: Int = 100): List<OrionSkillAuditEntry> = skillRuntime.skillHistory(limit)
    fun exportSkillHistory(limit: Int = 500): String = skillRuntime.exportSkillHistory(limit)
    fun setSkillEnabled(skillId: String, enabled: Boolean) = skillRuntime.setSkillEnabled(skillId, enabled)
    fun setSkillTriggers(skillId: String, triggers: List<String>) = skillRuntime.setSkillTriggers(skillId, triggers)
    fun grantSkill(skillId: String) = skillRuntime.grantSkill(skillId)
    fun revokeSkill(skillId: String) = skillRuntime.revokeSkill(skillId)
    fun exportSkillConfiguration(passphrase: CharArray): String = skillRuntime.exportSkillConfiguration(passphrase)
    fun importSkillConfiguration(bundle: String, passphrase: CharArray) = skillRuntime.importSkillConfiguration(bundle, passphrase)
    /** Lazy so a Keystore/database provider failure cannot prevent basic ORION startup. */
    val universalMemoryRepository: AndroidEncryptedUniversalMemoryRepository by lazy {
        AndroidEncryptedUniversalMemoryRepository(appContext)
    }
    val universalMemoryCoordinator: UniversalMemoryCoordinator by lazy {
        UniversalMemoryCoordinator(universalMemoryRepository) { memory.isPersonalMemoryEnabled() }
    }

    fun rememberUniversal(request: MemoryWriteRequest): MemoryWriteResult =
        universalMemoryCoordinator.remember(request)

    fun searchUniversalMemory(request: MemorySearchRequest): List<MemoryRecord> =
        universalMemoryCoordinator.search(request)

    /** Called only after the user confirms the global personal-memory purge. */
    fun clearAllPersonalMemoryAfterConfirmation(): Int {
        val universalDeleted = universalMemoryCoordinator.deleteDomain(MemoryDomain.PERSONAL)
        val legacyDeleted = memory.clearMemoryAfterConfirmation()
        return universalDeleted + legacyDeleted
    }

    /** Stores one reviewed Web result through the shared encrypted KNOWLEDGE repository. */
    fun acquireResearchKnowledge(
        result: RankedResearchResult,
        evidence: ResearchEvidenceAssessment,
        explicitlySelected: Boolean,
        autoSaveEnabled: Boolean
    ): OrionLearningResult = OrionLearningEngine(AndroidOrionLearningMemorySink(this)).acquire(
        result = result,
        evidence = evidence,
        explicitlySelected = explicitlySelected,
        autoSaveEnabled = autoSaveEnabled,
        nowEpochMillis = System.currentTimeMillis().coerceAtLeast(0L)
    )

    /** Enregistre uniquement les résultats Web que l'utilisateur a explicitement choisi de conserver. */
    fun rememberResearchResults(results: List<WebSearchClient.Result>): Int {
        var stored = 0
        results.take(10).forEach { result ->
            val safeUrl = ResearchSourceUrlPolicy.canonicalize(result.url) ?: return@forEach
            if (!KnowledgeAcquisitionPolicy.maySave(result.relevance, explicitlySelected = true, autoSaveEnabled = false)) {
                return@forEach
            }
            val now = System.currentTimeMillis().coerceAtLeast(0L)
            val content = buildString {
                append(result.snippet.take(1_200))
                append("\\n\\nSource : ").append(safeUrl.take(1_200))
                append("\\nFournisseur : ").append(result.providerId.take(80))
                append("\\nEmpreinte : ").append(result.fingerprint.take(64))
                append("\\nCollecté le : ").append(result.collectedAtEpochMillis)
                result.publishedAtEpochMillis?.let { append("\\nPublié le : ").append(it) }
            }.take(10_000)
            val outcome = runCatching {
                universalMemoryCoordinator.remember(
                    MemoryWriteRequest(
                        domain = MemoryDomain.KNOWLEDGE,
                        category = "web_research",
                        subject = result.title.take(300),
                        content = content,
                        source = safeUrl.take(1_000),
                        tags = setOf("web", "research", result.providerId.take(48)),
                        importance = 55,
                        explicitlyRequested = true,
                        nowEpochMillis = now
                    )
                )
            }.getOrNull()
            if (outcome is MemoryWriteResult.Stored) stored++
        }
        return stored
    }
    private val webSearchClient by lazy { WebSearchClient() }
    @Volatile private var latestWebResults: List<WebSearchClient.Result> = emptyList()

    /** Recherche bornée partagée par le chat, la voix et l'écran Web. */
    fun searchWeb(query: String, limit: Int = 6): List<WebSearchClient.Result> {
        val found = webSearchClient.search(query, limit)
        latestWebResults = found.toList()
        return latestWebResults
    }

    fun latestResearchResults(): List<WebSearchClient.Result> = latestWebResults.toList()

    private fun formatWebAnswer(query: String, results: List<WebSearchClient.Result>): String =
        if (results.isEmpty()) {
            "Je n'ai trouvé aucun résultat Web exploitable pour « $query ». Vérifie ta connexion ou reformule la recherche."
        } else {
            "Voici les informations trouvées sur le Web pour « $query ». Les extraits sont des résumés de résultats et doivent être vérifiés auprès des sources :\n\n" +
                results.take(5).joinToString("\n\n") { result ->
                    buildString {
                        append("• ").append(result.title)
                        if (result.snippet.isNotBlank()) append("\n").append(result.snippet)
                        append("\nSource : ").append(result.url)
                        append("\nFournisseur : ").append(result.providerId)
                        append(" · Pertinence : ").append((result.relevance * 100).toInt()).append("%")
                    }
                }
        }

    private val llama = LlamaCppBridge.shared
    // Un remplacement de modèle doit libérer le contexte llama.cpp avant l'échange du fichier.
    val models = GgufModelStore(appContext) { llama.unload() }
    val modelLibrary = LocalModelLibrary(appContext)
    val documents = DocumentStore(appContext)
    private val capabilityProvider = AndroidCapabilityProfileProvider(appContext)

    /** Creates a fresh resource budget from current device telemetry; never caches stale RAM/thermal data. */
    fun createResourceManager(): OrionResourceManager = platformEngines.resourceManager(capabilityProvider.collect())
    private val responseLock = ReentrantLock()
    private val conversationSession = ConversationSession(maxTurns = 12, maxCharsPerTurn = 2_000)
    private val pendingMemoryDeletion = PendingMemoryDeletion()
    private val modelOperationLock = ReentrantLock()
    private val personaPrompt: String by lazy {
        runCatching { appContext.assets.open("ORION_PERSONA_FR.txt").bufferedReader(Charsets.UTF_8).use { it.readText() } }
            .getOrElse { "Tu es ORION, assistant personnel francophone. Réponds avec calme, précision et honnêteté." }
    }

    /** Liste les modèles GGUF privés validés; à appeler depuis l'écran de gestion, pas à chaque message. */
    fun scanInstalledModels(): LocalModelInventory.ScanResult {
        val profile = capabilityProvider.collect()
        return models.scanInstalledModels(profile.cpuArchitecture)
    }

    /** Active un modèle de la bibliothèque par son identifiant dérivé du SHA-256. */
    fun activateLibraryModel(modelId: String): File = modelOperationLock.withLock {
        val file = modelLibrary.findById(modelId)
            ?: throw IllegalArgumentException("Modèle absent de la bibliothèque locale.")
        models.activateLibraryModel(file)
    }

    /** Déclare explicitement les tâches d'un modèle; aucune licence ni provenance n'est déduite. */
    fun declareLibraryModelCapabilities(
        modelId: String,
        displayName: String,
        maxContextTokens: Int,
        tasks: Set<ModelTask>
    ): ModelCatalogEntry = modelOperationLock.withLock {
        modelLibrary.declareCapabilities(modelId, displayName, maxContextTokens, tasks)
    }

    /** Activation et chargement indivisibles vis-à-vis des autres opérations du moteur. */
    fun activateAndLoadLibraryModel(modelId: String): Boolean = modelOperationLock.withLock {
        val file = modelLibrary.findById(modelId)
            ?: throw IllegalArgumentException("Modèle absent de la bibliothèque locale.")
        models.activateLibraryModel(file)
        loadActiveModel()
    }

    fun isNativeRuntimeAvailable(): Boolean = LlamaCppBridge.available
    fun isModelLoaded(): Boolean = llama.isLoaded()

    fun loadActiveModel(contextSize: Int = 640): Boolean = modelOperationLock.withLock {
        if (!LlamaCppBridge.available) return@withLock false
        val model = models.activeFile() ?: return@withLock false
        val profile = capabilityProvider.collect()
        // Ne pas réévaluer la RAM après le chargement : le modèle occupe déjà cette mémoire.
        // Une pression mémoire ou une température sévère/critique impose l'arrêt.
        if (profile.lowMemory || profile.thermalSeverity >= 3) {
            if (llama.isLoaded()) llama.unload()
            return@withLock false
        }
        if (llama.isLoadedFrom(model, models.activeSha256())) return@withLock true
        val requestedContext = contextSize.coerceIn(512, 768)
        val safeContext = when (AdaptiveResourcePolicy.recommendMode(profile)) {
            OrionPerformanceMode.ECO -> 512
            OrionPerformanceMode.BALANCED -> requestedContext.coerceAtMost(640)
            OrionPerformanceMode.PERFORMANCE, OrionPerformanceMode.MAXIMUM -> requestedContext
        }
        // Le catalogue ne référence que le GGUF actif dont l'empreinte a été validée.
        // Les métadonnées non lues dans le fichier restent explicitement "unknown" :
        // aucun routage vision/audio/coding n'est déduit du seul nom du fichier.
        val checksum = models.activeSha256() ?: return@withLock false
        val entry = LocalModelCatalogFactory.importedGguf(
            file = model,
            sha256 = checksum,
            architecture = profile.cpuArchitecture
        ) ?: return@withLock false
        val catalog = ModelCatalog(listOf(entry))
        val selection = catalog.select(
            profile,
            ModelCatalogRequest(
                task = ModelTask.GENERAL_CHAT,
                contextTokens = safeContext,
                runtimeBackend = "llama.cpp"
            )
        )
        if (selection.entry?.id != entry.id) {
            // A model rejected by the broker is an ordinary unavailable state, not an app crash.
            if (llama.isLoaded()) llama.unload()
            return@withLock false
        }
        llama.ensureLoaded(models, safeContext)
    }

    /**
     * Choisit un modèle de la bibliothèque pour la tâche détectée.
     * Les modèles spécialisés ne sont sélectionnés que si leur manifeste déclare
     * explicitement la tâche; sinon ORION retombe sur GENERAL_CHAT.
     */
    private fun loadModelForTask(task: ModelTask): Boolean = modelOperationLock.withLock {
        val profile = capabilityProvider.collect()
        val requestedContext = when (AdaptiveResourcePolicy.recommendMode(profile)) {
            OrionPerformanceMode.ECO -> 512
            OrionPerformanceMode.BALANCED -> 640
            OrionPerformanceMode.PERFORMANCE, OrionPerformanceMode.MAXIMUM -> 768
        }
        // Ne lance pas un hachage de plusieurs Gio au milieu d'une conversation.
        // L'écran Intelligence peuple ce cache sur Dispatchers.IO; sinon le slot actif reste disponible.
        val entries = modelLibrary.cachedEntries() ?: return@withLock loadActiveModel(requestedContext)
        val catalog = runCatching { ModelCatalog(entries) }.getOrNull()

        val requested = catalog?.select(
            profile,
            ModelCatalogRequest(task, requestedContext, "llama.cpp")
        )
        val selected = requested?.entry ?: if (task != ModelTask.GENERAL_CHAT) {
            catalog?.select(
                profile,
                ModelCatalogRequest(ModelTask.GENERAL_CHAT, requestedContext, "llama.cpp")
            )?.entry
        } else null

        if (selected == null) {
            // Préserve le modèle actif historique si la bibliothèque ne contient
            // aucun candidat admissible; la vérification du broker reste obligatoire.
            return@withLock loadActiveModel(requestedContext)
        }

        val selectedFile = modelLibrary.findById(selected.id) ?: return@withLock false
        val active = models.activeFile()
        val activeHash = models.activeSha256()
        if (active?.canonicalFile != selectedFile.canonicalFile || activeHash != selected.sha256) {
            models.activateLibraryModel(selectedFile)
        }
        // La compatibilité avec la tâche demandée a déjà été vérifiée sur l'entrée
        // de bibliothèque sélectionnée; le slot historique est ensuite revalidé
        // comme GGUF exécutable générique avant l'appel natif.
        return@withLock loadActiveModel(requestedContext)
    }

    fun unloadModel() = modelOperationLock.withLock { llama.unload() }

    /** Traite une demande écrite ou vocale avec le même chemin d'exécution. */
    fun respond(message: String): String = responseLock.withLock {
        val clean = message.trim().take(1600)
        if (clean.isBlank()) return@withLock "Je n'ai pas reçu de demande."
        // Les résultats Web sont propres à chaque requête, y compris les commandes de compétence.
        latestWebResults = emptyList()
        // Les paramètres d'une compétence sont recueillis avant toute nouvelle interprétation.
        if (skillRuntime.hasPendingArgumentCollection()) {
            val argumentAnswer = skillRuntime.continueArguments(clean)
            memory.saveConversationEntry("MOI: $clean")
            memory.saveConversationEntry("ORION: $argumentAnswer")
            saveUniversalConversation("user", clean)
            saveUniversalConversation("assistant", argumentAnswer)
            return@withLock argumentAnswer
        }
        // Les confirmations de compétences sont traitées avant toute autre interprétation.
        if (skillRuntime.hasPendingConfirmation()) {
            val confirmationAnswer = skillRuntime.confirm(clean)
            memory.saveConversationEntry("MOI: $clean")
            memory.saveConversationEntry("ORION: $confirmationAnswer")
            saveUniversalConversation("user", clean)
            saveUniversalConversation("assistant", confirmationAnswer)
            return@withLock confirmationAnswer
        }
        // Quelques compétences de diagnostic sont directement accessibles par phrase exacte.
        val skillAnswer = skillRuntime.dispatchExactPhrase(clean)
        if (skillAnswer != null) {
            memory.saveConversationEntry("MOI: $clean")
            memory.saveConversationEntry("ORION: $skillAnswer")
            saveUniversalConversation("user", clean)
            saveUniversalConversation("assistant", skillAnswer)
            return@withLock skillAnswer
        }
        val normalized = ConversationUnderstanding.normalize(clean)
        if (normalized == "confirmer la suppression") {
            val target = pendingMemoryDeletion.confirm(clean)
            val deleted = if (target == null) 0 else runCatching {
                memory.forgetAfterExplicitConfirmation(target) + forgetUniversalPersonal(target)
            }.getOrDefault(0)
            val answer = when {
                target == null -> "Aucune suppression en attente n'a été confirmée; la demande a expiré ou n'existe plus."
                deleted > 0 -> "$deleted souvenir(s) correspondant(s) supprimé(s) après confirmation."
                else -> "Confirmation reçue, mais aucun souvenir correspondant n'a été trouvé."
            }
            memory.saveConversationEntry("MOI: $clean")
            memory.saveConversationEntry("ORION: $answer")
            saveUniversalConversation("user", clean)
            saveUniversalConversation("assistant", answer)
            return@withLock answer
        }
        if (pendingMemoryDeletion.isPending() && normalized !in setOf("annule", "annuler", "cancel", "stop")) {
            pendingMemoryDeletion.cancel()
        }
        if (normalized in setOf("annule", "annuler", "cancel", "stop")) {
            pendingMemoryDeletion.cancel();
            val cancelled = conversationSession.cancelClarification()
            val answer = if (cancelled) "D'accord, j'annule la demande en attente." else memory.respond(clean)
            memory.saveConversationEntry("MOI: $clean")
            memory.saveConversationEntry("ORION: $answer")
            saveUniversalConversation("user", clean)
            saveUniversalConversation("assistant", answer)
            return@withLock answer
        }

        val pending = conversationSession.pending()
        val previousUser = conversationSession.previousUserText()
        val previousAssistant = conversationSession.previousAssistantText()
        val effectiveRequest = if (pending != null) {
            conversationSession.appendClarification(clean) ?: clean
        } else clean
        val analysis = ConversationUnderstanding.analyze(
            effectiveRequest,
            previousUserText = previousUser,
            previousAssistantText = previousAssistant
        )
        if (pending == null) conversationSession.add(ConversationSession.Role.USER, clean)

        memory.saveConversationEntry("MOI: $clean")
        saveUniversalConversation("user", clean)

        // Une suppression demandée dans le chat ne contourne jamais la confirmation UI.
        // Le moteur historique exposait auparavant une suppression ciblée immédiate.
        if (analysis.intent == ConversationIntent.MEMORY_DELETE) {
            val globalDelete = analysis.normalizedText in setOf(
                "supprime tous mes souvenirs", "efface toute ma memoire", "delete all my memories"
            )
            val target = if (globalDelete) null else memoryDeletionTarget(clean)
            val answer = when {
                globalDelete -> memory.respond(clean)
                target.isNullOrBlank() -> "Précise quel souvenir tu souhaites supprimer. Aucune donnée n'a été modifiée."
                else -> {
                    pendingMemoryDeletion.request(target)
                    "Tu demandes la suppression du souvenir correspondant à « ${target.take(180)} ». Pour confirmer, envoie exactement « CONFIRMER LA SUPPRESSION » dans les deux minutes. Toute autre demande annulera cette confirmation. Aucune donnée n'a été supprimée pour l'instant."
                }
            }
            memory.saveConversationEntry("ORION: $answer")
            saveUniversalConversation("assistant", answer)
            conversationSession.add(ConversationSession.Role.ASSISTANT, answer)
            return@withLock answer
        }

        // Les commandes de mémoire non destructives restent déterministes.
        if (isMemoryCommand(clean)) {
            persistExplicitPersonalMemory(clean)
            val answer = memory.respond(clean)
            memory.saveConversationEntry("ORION: $answer")
            saveUniversalConversation("assistant", answer)
            conversationSession.add(ConversationSession.Role.ASSISTANT, answer)
            return@withLock answer
        }

        when (ConversationClarificationPolicy.decide(analysis)) {
            ClarificationDecision.ASK_USER -> {
                val question = analysis.clarificationQuestion ?: "Peux-tu préciser ta demande ?"
                conversationSession.beginClarification(effectiveRequest, question)
                memory.saveConversationEntry("ORION: $question")
                saveUniversalConversation("assistant", question)
                conversationSession.add(ConversationSession.Role.ASSISTANT, question)
                return@withLock question
            }
            ClarificationDecision.REQUIRE_CONFIRMATION,
            ClarificationDecision.REFUSE_AUTOMATION -> {
                // Aucun exécuteur d'action n'est branché à ce chemin conversationnel.
                // Ne jamais simuler une confirmation ni prétendre avoir agi.
                val answer = "Je comprends la demande, mais je ne dispose pas ici d'un exécuteur autorisé pour réaliser cette action. Rien n'a été envoyé, publié, acheté ou supprimé."
                memory.saveConversationEntry("ORION: $answer")
                saveUniversalConversation("assistant", answer)
                conversationSession.add(ConversationSession.Role.ASSISTANT, answer)
                return@withLock answer
            }
            ClarificationDecision.PROCEED -> Unit
        }

        if (analysis.intent == ConversationIntent.WEB_RESEARCH) {
            val query = ResearchQueryPlanner.plan(analysis.resolvedText)
            val answer = if (query == null) {
                "Quel sujet souhaites-tu que je recherche sur le Web ?"
            } else {
                val found = runCatching { searchWeb(query) }.getOrElse { emptyList() }
                formatWebAnswer(query, found)
            }
            memory.saveConversationEntry("ORION: $answer")
            saveUniversalConversation("assistant", answer)
            conversationSession.add(ConversationSession.Role.ASSISTANT, answer)
            return@withLock answer
        }

        val documentMatches = runCatching { documents.search(analysis.resolvedText) }.getOrDefault(emptyList())
        val universalContext = universalMemoryContext(analysis.resolvedText)
        val response = try {
            val generated = if (loadModelForTask(analysis.modelTask)) {
                // Le résumé de l'ancien magasin peut contenir des souvenirs personnels : ne l'injecte jamais si la mémoire personnelle est désactivée.
                val memories = if (memory.isPersonalMemoryEnabled()) memory.memorySummary().take(550) else ""
                val recent = conversationSession.context(1500)
                val documentContext = documentMatches.joinToString("\n\n") {
                    "DOCUMENT ${it.first.name}:\n${it.second}"
                }.take(1500)
                val prompt = ConversationPromptBuilder.build(
                    persona = personaPrompt,
                    analysis = analysis,
                    recentConversation = recent,
                    memoryContext = universalContext + "\n" + memories,
                    documentContext = documentContext,
                    maxChars = 8_000
                )
                runCatching { llama.generate(prompt, 160) }.getOrNull()
            } else null

            if (!generated.isNullOrBlank() && !generated.startsWith("[ORION]")) {
                generated.trim()
            } else if (documentMatches.isNotEmpty() && isDocumentQuestion(clean)) {
                "Voici les passages trouvés dans tes documents locaux :\n" +
                    documentMatches.joinToString("\n\n") { "${it.first.name} :\n${it.second}" }
            } else {
                memory.respond(analysis.resolvedText)
            }
        } catch (_: Exception) {
            "Une erreur du moteur local est survenue. Vérifie le modèle GGUF et réessaie."
        }
        val finalResponse = if (WebResearchRoutingPolicy.shouldFallback(analysis, response)) {
            val query = ResearchQueryPlanner.plan(analysis.resolvedText) ?: analysis.resolvedText.take(240)
            val found = runCatching { searchWeb(query) }.getOrDefault(emptyList())
            if (found.isNotEmpty()) formatWebAnswer(query, found)
            else "$response\n\nLa recherche Web de secours n'a fourni aucun résultat exploitable."
        } else response
        memory.saveConversationEntry("ORION: $finalResponse")
        saveUniversalConversation("assistant", finalResponse)
        conversationSession.add(ConversationSession.Role.ASSISTANT, finalResponse)
        finalResponse
    }

    /**
     * Seules les formulations explicites de mémorisation créent un souvenir personnel.
     * Les questions générales du type « que sais-tu de… » ne déclenchent jamais d'écriture.
     */
    private fun persistExplicitPersonalMemory(command: String) {
        val normalized = Normalizer.normalize(command.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        val prefixes = listOf(
            "souviens-toi que", "souviens toi que", "retiens que",
            "memorise que", "n'oublie pas que"
        )
        val prefix = prefixes.firstOrNull { normalized.startsWith(it) } ?: return
        val fact = command.drop(prefix.length).trim().trimStart(':', '-', ' ')
        if (fact.isBlank()) return
        runCatching {
            val subject = fact.take(300)
            universalMemoryCoordinator.remember(
                MemoryWriteRequest(
                    domain = MemoryDomain.PERSONAL,
                    category = "user_fact",
                    subject = subject,
                    content = fact.take(10_000),
                    source = "orion://explicit-user-request",
                    tags = setOf("user", "explicit", "personal"),
                    importance = 85,
                    explicitlyRequested = true,
                    nowEpochMillis = System.currentTimeMillis().coerceAtLeast(0L)
                )
            )
        }
    }

    /**
     * Enregistre les échanges dans le dépôt partagé sans les classer comme
     * souvenirs personnels. L'échec du dépôt ne doit jamais bloquer la réponse.
     */
    private fun saveUniversalConversation(role: String, content: String) {
        runCatching {
            val now = System.currentTimeMillis().coerceAtLeast(0L)
            universalMemoryCoordinator.remember(
                MemoryWriteRequest(
                    domain = MemoryDomain.CONVERSATION,
                    category = "conversation_turn",
                    subject = role,
                    content = content.take(10_000),
                    source = "orion://conversation",
                    tags = setOf(role, "conversation"),
                    importance = if (role == "user") 55 else 45,
                    nowEpochMillis = now
                )
            )
        }
    }

    /**
     * Recherche bornée dans les domaines autorisés. Les souvenirs personnels
     * ne sont consultés que si le réglage correspondant est actif.
     */
    private fun universalMemoryContext(query: String): String = runCatching {
        val domains = linkedSetOf(
            MemoryDomain.KNOWLEDGE,
            MemoryDomain.DOCUMENT,
            MemoryDomain.TASK
        )
        if (memory.isPersonalMemoryEnabled()) domains += MemoryDomain.PERSONAL
        universalMemoryCoordinator.search(
            MemorySearchRequest(query = query, domains = domains, limit = 5)
        ).joinToString("\n\n") { record ->
            "[${record.domain.name} · ${record.category} · ${record.subject}]\n" +
                record.content.take(900)
        }.take(2200)
    }.getOrDefault("")

    private fun memoryDeletionTarget(command: String): String? {
        val normalized = ConversationUnderstanding.normalize(command)
        val prefix = when {
            normalized.startsWith("oublie ") && !normalized.startsWith("oublie de ") ->
                Regex("(?i)^oublie\\s+")
            normalized.startsWith("supprime de ma memoire ") -> Regex("(?i)^supprime de ma m[eé]moire\\s+")
            normalized.startsWith("efface de ma memoire ") -> Regex("(?i)^efface de ma m[eé]moire\\s+")
            else -> return null
        }
        return prefix.replaceFirst(command.trim(), "").trim().trimStart(':', '-', ' ').take(300)
            .takeIf { it.length >= 2 }
    }

    private fun forgetUniversalPersonal(query: String): Int = runCatching {
        val tokens = ConversationUnderstanding.normalize(query).split(" ").filter { it.length >= 3 }
        if (tokens.isEmpty()) return@runCatching 0
        val matches = universalMemoryCoordinator.search(
            MemorySearchRequest(query = query, domains = setOf(MemoryDomain.PERSONAL), limit = 20)
        )
        matches.filter { record ->
            val searchable = ConversationUnderstanding.normalize(record.subject + " " + record.content)
            tokens.all { token -> searchable.contains(token) }
        }.count { record -> runCatching { universalMemoryRepository.delete(record.id) }.getOrDefault(false) }
    }.getOrDefault(0)

    private fun isMemoryCommand(text: String): Boolean {
        val normalized = ConversationUnderstanding.normalize(text)
        val explicitForget = normalized.startsWith("oublie ") && !normalized.startsWith("oublie de ")
        return explicitForget || listOf(
            "souviens toi que", "retiens que", "memorise que", "n oublie pas que",
            "supprime de ma memoire", "efface de ma memoire", "efface toute ma memoire",
            "supprime tous mes souvenirs", "qu est ce que tu sais de moi", "que sais tu de moi",
            "retrouve dans ma memoire", "montre mes souvenirs", "qu est ce que tu te rappelles de moi",
            "que te rappelles tu de moi", "what do you know about me", "what do you remember about me",
            "show my memories", "combien de souvenirs"
        ).any { normalized.contains(it) }
    }

    private fun isDocumentQuestion(text: String): Boolean {
        val value = text.lowercase()
        return listOf("document", "fichier", "pdf", "docx", "dans mes", "dans le texte", "dans ce document")
            .any { value.contains(it) }
    }
}
