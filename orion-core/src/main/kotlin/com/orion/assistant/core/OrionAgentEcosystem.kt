package com.orion.assistant.core

import java.util.concurrent.atomic.AtomicLong

/** Direct-interaction tier versus background/deep-work tier. */
enum class OrionAgentTier { PRIMARY, SECONDARY }

/** Every persona supports both output modes; the UI decides which is active. */
enum class OrionAgentCommunicationMode { WRITTEN, VOCAL }

enum class OrionAgentMessageKind { REQUEST, KNOWLEDGE, RESULT, REVIEW, ALERT }

enum class OrionAgentMessagePriority(val rank: Int) {
    CRITICAL(0), HIGH(1), NORMAL(2), LOW(3)
}

data class OrionAgentInteractionProfile(
    val persona: OrionAgentPersona,
    val tier: OrionAgentTier,
    val communicationModes: Set<OrionAgentCommunicationMode> =
        OrionAgentCommunicationMode.values().toSet(),
    val writtenStyle: String = persona.conversationalStyle,
    val spokenStyle: String = persona.conversationalStyle,
    val voice: OrionAgentVoiceProfile
) {
    init {
        require(writtenStyle.isNotBlank() && writtenStyle.length <= 240)
        require(spokenStyle.isNotBlank() && spokenStyle.length <= 240)
        require(communicationModes.containsAll(
            setOf(OrionAgentCommunicationMode.WRITTEN, OrionAgentCommunicationMode.VOCAL)
        ))
    }
}

data class OrionAgentVoiceProfile(
    val id: String,
    val description: String,
    val languageTag: String = "fr-FR",
    /** Preferred installed TTS voice-name fragments, in preference order. */
    val preferredVoiceNameFragments: List<String>,
    /** Used only when no matching installed voice exists. */
    val fallbackPitch: Float,
    /** Used only when no matching installed voice exists. */
    val fallbackSpeechRate: Float
) {
    init {
        require(id.isNotBlank())
        require(description.isNotBlank())
        require(fallbackPitch in 0.75f..1.25f)
        require(fallbackSpeechRate in 0.80f..1.20f)
    }
}

data class OrionAvailableVoice(val name: String, val languageTag: String)

data class OrionResolvedVoice(
    val profile: OrionAgentVoiceProfile,
    val installedVoiceName: String?,
    val usesEngineDefault: Boolean
)

/**
 * Canonical two-tier organization and per-agent communication/voice identity.
 * A voice profile is a preference contract, not a guarantee that a device has
 * a matching neural voice installed. Platform adapters must report fallback.
 */
object OrionAgentEcosystem {
    private val primaryIds = setOf(
        "orion", "athena", "hephaestus", "thoth", "seshat", "harmonia", "bes"
    )

    private val writtenStyles = mapOf(
        "orion" to "Réponses structurées, précises et hiérarchisées ; distingue les faits, les limites et les décisions.",
        "athena" to "Analyses en étapes, arguments comparés et recommandations avec leurs compromis.",
        "hephaestus" to "Explications techniques concrètes, exemples vérifiables et attention aux prérequis.",
        "argus" to "Constats factuels, risques classés et mesures défensives clairement justifiées.",
        "hygieia" to "Rapports de contrôle, critères explicites et résultats séparant PASS, FAIL et NON TESTÉ.",
        "horus" to "Vues d'ensemble synthétiques, dépendances et conséquences à long terme.",
        "ptah" to "Spécifications nettes, interfaces, contraintes et plans de réalisation.",
        "thoth" to "Explications documentées, raisonnement scientifique et incertitudes signalées.",
        "seshat" to "Informations organisées, définitions précises, références et provenance.",
        "mnemosyne" to "Rappels sobres, chronologie et séparation entre faits mémorisés et déductions.",
        "sophia" to "Cours progressifs, définitions simples, exemples puis vérification de compréhension.",
        "apollo" to "Plans d'apprentissage réalistes, étapes et échéances explicites.",
        "hermes" to "Messages prêts à l'emploi, synthèses concises et organisation claire.",
        "iris" to "Formulations nuancées, diplomatiques et adaptées à l'interlocuteur.",
        "maat" to "Décisions motivées, règles applicables et responsabilités explicites.",
        "isis" to "Propositions créatives structurées, variantes et cohérence avec le brief.",
        "bes" to "Messages naturels, légers et spontanés, sans familiarité imposée.",
        "kronos" to "Chronologies, échéances, priorités et séquences sans ambiguïté.",
        "demeter" to "Bilans concrets, ressources chiffrées et hypothèses visibles.",
        "talos" to "Procédures opérationnelles, états système et précautions avant action.",
        "harmonia" to "Synthèses collectives, attribution des rôles et résolution des dépendances."
    )

    private val spokenStyles = mapOf(
        "orion" to "Débit posé, phrases fluides, articulation nette et pauses courtes avant les décisions.",
        "athena" to "Voix calme, débit mesuré et intonation qui souligne les étapes du raisonnement.",
        "hephaestus" to "Ton direct, articulation précise et rythme régulier pour les explications techniques.",
        "argus" to "Élocution ferme, concise et vigilante, sans dramatisation.",
        "hygieia" to "Prononciation claire, ton impartial et pauses sur les résultats de contrôle.",
        "horus" to "Débit ample et calme, avec une intonation de synthèse.",
        "ptah" to "Rythme pragmatique, phrases courtes et vocabulaire technique bien articulé.",
        "thoth" to "Débit pédagogique, articulation soignée et pauses entre formule, méthode et résultat.",
        "seshat" to "Voix douce et ordonnée, débit régulier et transitions explicites.",
        "mnemosyne" to "Ton discret, rythme lent et rappels formulés sans insistance.",
        "sophia" to "Voix chaleureuse, débit progressif et explications segmentées.",
        "apollo" to "Ton encourageant, rythme dynamique mais mesuré.",
        "hermes" to "Élocution élégante, fluide et concise.",
        "iris" to "Intonation diplomatique, débit équilibré et vocabulaire nuancé.",
        "maat" to "Ton neutre, articulation stable et absence d'emphase.",
        "isis" to "Voix expressive, variations mesurées et présentation imagée.",
        "bes" to "Ton convivial, spontané et léger, sans exagération.",
        "kronos" to "Débit régulier, pauses nettes sur les dates et les échéances.",
        "demeter" to "Voix posée, pragmatique et rassurante, avec accent sur les chiffres utiles.",
        "talos" to "Ton stable, concis et opérationnel.",
        "harmonia" to "Voix harmonieuse, transitions souples et synthèse calme."
    )

    private val voices = mapOf(
        "orion" to voice("orion.primary", "Voix posée, grave et maîtrisée", listOf("orion", "en-gb", "male"), 0.92f, 0.96f),
        "athena" to voice("athena.measured", "Voix claire, assurée et mesurée", listOf("athena", "female", "en-gb"), 1.04f, 0.94f),
        "hephaestus" to voice("hephaestus.precise", "Voix nette, stable et technique", listOf("hephaestus", "male", "en-us"), 0.98f, 0.98f),
        "argus" to voice("argus.alert", "Voix ferme et attentive", listOf("argus", "male"), 0.94f, 1.00f),
        "hygieia" to voice("hygieia.clear", "Voix claire et neutre", listOf("hygieia", "female"), 1.06f, 0.98f),
        "horus" to voice("horus.composed", "Voix ample et calme", listOf("horus", "male", "en-gb"), 0.96f, 0.92f),
        "ptah" to voice("ptah.engineering", "Voix précise et directe", listOf("ptah", "male"), 0.97f, 1.02f),
        "thoth" to voice("thoth.academic", "Voix académique, articulée et didactique", listOf("thoth", "male", "fr-fr"), 1.00f, 0.91f),
        "seshat" to voice("seshat.organized", "Voix douce, claire et méthodique", listOf("seshat", "female", "fr-fr"), 1.08f, 0.93f),
        "mnemosyne" to voice("mnemosyne.soft", "Voix douce et discrète", listOf("mnemosyne", "female"), 1.10f, 0.88f),
        "sophia" to voice("sophia.warm", "Voix chaleureuse et pédagogique", listOf("sophia", "female"), 1.12f, 0.96f),
        "apollo" to voice("apollo.optimistic", "Voix lumineuse et encourageante", listOf("apollo", "male"), 1.05f, 1.04f),
        "hermes" to voice("hermes.polished", "Voix élégante et fluide", listOf("hermes", "male", "en-gb"), 0.99f, 1.03f),
        "iris" to voice("iris.diplomatic", "Voix diplomatique et équilibrée", listOf("iris", "female"), 1.03f, 0.97f),
        "maat" to voice("maat.neutral", "Voix neutre et impartiale", listOf("maat", "female"), 1.00f, 0.95f),
        "isis" to voice("isis.creative", "Voix expressive et nuancée", listOf("isis", "female"), 1.09f, 1.02f),
        "bes" to voice("bes.friendly", "Voix conviviale et enjouée", listOf("bes", "male"), 1.07f, 1.06f),
        "kronos" to voice("kronos.steady", "Voix régulière et ponctuelle", listOf("kronos", "male"), 0.93f, 0.90f),
        "demeter" to voice("demeter.grounded", "Voix pragmatique et rassurante", listOf("demeter", "female"), 0.98f, 0.94f),
        "talos" to voice("talos.stable", "Voix stable et opérationnelle", listOf("talos", "male"), 0.90f, 0.99f),
        "harmonia" to voice("harmonia.coordinator", "Voix harmonieuse et diplomatique", listOf("harmonia", "female", "fr-fr"), 1.05f, 0.95f)
    )

    private fun voice(
        id: String,
        description: String,
        fragments: List<String>,
        pitch: Float,
        rate: Float
    ) = OrionAgentVoiceProfile(id, description, preferredVoiceNameFragments = fragments,
        fallbackPitch = pitch, fallbackSpeechRate = rate)

    fun allProfiles(): List<OrionAgentInteractionProfile> =
        OrionAgentPersonaCatalog.all().map { persona ->
            OrionAgentInteractionProfile(
                persona = persona,
                tier = if (persona.id in primaryIds) OrionAgentTier.PRIMARY else OrionAgentTier.SECONDARY,
                writtenStyle = requireNotNull(writtenStyles[persona.id]),
                spokenStyle = requireNotNull(spokenStyles[persona.id]),
                voice = requireNotNull(voices[persona.id]) {
                    "Missing voice profile for ${persona.id}"
                }
            )
        }

    fun find(agentId: String): OrionAgentInteractionProfile? =
        allProfiles().firstOrNull { it.persona.id == agentId.trim().lowercase() }

    fun primaryAgents(): List<OrionAgentInteractionProfile> =
        allProfiles().filter { it.tier == OrionAgentTier.PRIMARY }

    fun secondaryAgents(): List<OrionAgentInteractionProfile> =
        allProfiles().filter { it.tier == OrionAgentTier.SECONDARY }

    fun resolveVoice(
        agentId: String,
        installedVoices: List<OrionAvailableVoice>
    ): OrionResolvedVoice? {
        val profile = find(agentId)?.voice ?: return null
        // Only an agent-specific voice name is considered a true voice match.
        // Generic labels such as "male" or "female" would make several agents
        // silently share one voice and suppress their individual fallback profile.
        val agentVoiceToken = profile.preferredVoiceNameFragments.firstOrNull()
        val matching = agentVoiceToken?.let { token ->
            installedVoices.firstOrNull { candidate ->
                candidate.languageTag.equals(profile.languageTag, ignoreCase = true) &&
                    candidate.name.contains(token, ignoreCase = true)
            } ?: installedVoices.firstOrNull { candidate ->
                candidate.name.contains(token, ignoreCase = true)
            }
        }
        return OrionResolvedVoice(profile, matching?.name, usesEngineDefault = matching == null)
    }
}

data class OrionAgentMessage(
    val id: Long,
    val missionId: String,
    val senderId: String,
    val recipientId: String,
    val kind: OrionAgentMessageKind,
    val priority: OrionAgentMessagePriority,
    val content: String,
    /** Ordered route; repeated agents are forbidden to prevent collaboration loops. */
    val route: List<String>
)

enum class OrionAgentSendStatus { QUEUED, UNKNOWN_AGENT, NOT_REGISTERED, INVALID_ROUTE, LIMIT_REACHED }

data class OrionAgentSendResult(val status: OrionAgentSendStatus, val messageId: Long? = null)

enum class OrionAgentDispatchStatus { DELIVERED, EMPTY, HANDLER_FAILED }

data class OrionAgentDispatchResult(
    val status: OrionAgentDispatchStatus,
    val messageId: Long? = null,
    val errorType: String? = null
)

data class OrionAgentMissionDispatchReport(
    val dispatched: Int,
    val failed: Int,
    val remaining: Int
)

/**
 * Bounded, priority-aware internal message bus.
 *
 * Agents must be registered with real handlers before they can exchange
 * messages. Sending only queues; dispatch is explicit and bounded, preventing
 * recursive calls, infinite agent debates and unbounded model usage.
 */
class OrionInterAgentCommunicationSystem(
    private val maxMessagesPerMission: Int = 128,
    private val maxRouteLength: Int = 8,
    additionalAgentIds: Set<String> = emptySet()
) {
    private data class Pending(val message: OrionAgentMessage, val sequence: Long)

    private val knownAgentIds = (OrionAgentPersonaCatalog.all().map { it.id } + additionalAgentIds)
        .map { it.trim().lowercase() }.toSet()
    private val handlers = linkedMapOf<String, (OrionAgentMessage) -> Unit>()
    private val pending = mutableListOf<Pending>()
    private val missionCounts = mutableMapOf<String, Int>()
    private val ids = AtomicLong(1)
    private var sequence = 0L

    init {
        require(maxMessagesPerMission > 0)
        require(maxRouteLength >= 2)
    }

    @Synchronized
    fun register(agentId: String, handler: (OrionAgentMessage) -> Unit): Boolean {
        val id = agentId.trim().lowercase()
        if (id !in knownAgentIds || id in handlers) return false
        handlers[id] = handler
        return true
    }

    @Synchronized
    fun registeredAgentIds(): Set<String> = handlers.keys.toSet()

    @Synchronized
    fun send(
        senderId: String,
        recipientId: String,
        missionId: String,
        content: String,
        kind: OrionAgentMessageKind = OrionAgentMessageKind.REQUEST,
        priority: OrionAgentMessagePriority = OrionAgentMessagePriority.NORMAL,
        route: List<String> = listOf(senderId.trim().lowercase())
    ): OrionAgentSendResult {
        val sender = senderId.trim().lowercase()
        val recipient = recipientId.trim().lowercase()
        val mission = missionId.trim()
        if (sender !in knownAgentIds || recipient !in knownAgentIds) {
            return OrionAgentSendResult(OrionAgentSendStatus.UNKNOWN_AGENT)
        }
        if (sender !in handlers || recipient !in handlers) {
            return OrionAgentSendResult(OrionAgentSendStatus.NOT_REGISTERED)
        }
        if (mission.isBlank() || mission.length > 96 || content.isBlank() || content.length > 8_000) {
            return OrionAgentSendResult(OrionAgentSendStatus.INVALID_ROUTE)
        }
        val normalizedRoute = route.map { it.trim().lowercase() }
        if (sender == recipient || normalizedRoute.isEmpty() ||
            normalizedRoute.last() != sender || normalizedRoute.any { it !in knownAgentIds } ||
            normalizedRoute.distinct().size != normalizedRoute.size ||
            recipient in normalizedRoute || normalizedRoute.size >= maxRouteLength
        ) {
            return OrionAgentSendResult(OrionAgentSendStatus.INVALID_ROUTE)
        }
        val used = missionCounts[mission] ?: 0
        if (used >= maxMessagesPerMission) {
            return OrionAgentSendResult(OrionAgentSendStatus.LIMIT_REACHED)
        }
        val message = OrionAgentMessage(
            id = ids.getAndIncrement(),
            missionId = mission,
            senderId = sender,
            recipientId = recipient,
            kind = kind,
            priority = priority,
            content = content.trim(),
            route = normalizedRoute
        )
        missionCounts[mission] = used + 1
        pending += Pending(message, sequence++)
        return OrionAgentSendResult(OrionAgentSendStatus.QUEUED, message.id)
    }

    fun dispatchNext(missionId: String? = null): OrionAgentDispatchResult {
        val item: Pending
        val handler: (OrionAgentMessage) -> Unit
        synchronized(this) {
            val selected = pending
                .withIndex()
                .filter { missionId == null || it.value.message.missionId == missionId }
                .minWithOrNull(
                    compareBy<IndexedValue<Pending>> { it.value.message.priority.rank }
                        .thenBy { it.value.sequence }
                ) ?: return OrionAgentDispatchResult(OrionAgentDispatchStatus.EMPTY)
            item = pending.removeAt(selected.index)
            handler = handlers[item.message.recipientId]
                ?: return OrionAgentDispatchResult(
                    OrionAgentDispatchStatus.HANDLER_FAILED, item.message.id, "HandlerUnavailable"
                )
        }
        return try {
            handler(item.message.copy(route = item.message.route + item.message.recipientId))
            OrionAgentDispatchResult(OrionAgentDispatchStatus.DELIVERED, item.message.id)
        } catch (error: Exception) {
            OrionAgentDispatchResult(
                OrionAgentDispatchStatus.HANDLER_FAILED,
                item.message.id,
                error.javaClass.simpleName
            )
        }
    }

    fun dispatchMission(missionId: String, maxDispatches: Int = 32): OrionAgentMissionDispatchReport {
        require(missionId.isNotBlank() && maxDispatches > 0)
        var dispatched = 0
        var failed = 0
        repeat(maxDispatches) {
            when (dispatchNext(missionId).status) {
                OrionAgentDispatchStatus.DELIVERED -> dispatched++
                OrionAgentDispatchStatus.HANDLER_FAILED -> failed++
                OrionAgentDispatchStatus.EMPTY -> return@repeat
            }
        }
        return OrionAgentMissionDispatchReport(dispatched, failed, pendingCount(missionId))
    }

    @Synchronized
    fun pendingCount(missionId: String? = null): Int =
        pending.count { missionId == null || it.message.missionId == missionId }
}
