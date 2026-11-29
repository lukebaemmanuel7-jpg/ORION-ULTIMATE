package com.orion.assistant.core

import java.util.UUID

/** Capabilities are typed and allow-listed; skills cannot supply shell/code or arbitrary URLs. */
enum class OrionSkillCapability {
    MEMORY_SEARCH, WEB_SEARCH, DOCUMENT_READ_SELECTED, REMINDER_CREATE, REMINDER_CANCEL,
    MEMORY_SAVE_EXPLICIT, MODEL_STATUS, DEVICE_STATUS, SPEAK_TEXT, OPEN_APP
}

enum class OrionSkillRisk { READ_ONLY, LOCAL_CHANGE, EXTERNAL_EFFECT, SENSITIVE }

data class OrionSkillDefinition(
    val id: String,
    val version: Int,
    val name: String,
    val description: String,
    val triggers: Set<String>,
    val capability: OrionSkillCapability,
    val risk: OrionSkillRisk,
    val enabled: Boolean = true
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
        require(version in 1..1000)
        require(name.isNotBlank() && name.length <= 80)
        require(description.length <= 400)
        require(triggers.isNotEmpty() && triggers.size <= 24)
        require(triggers.all { VoiceActivationPolicy.normalize(it).isNotBlank() && it.length <= 100 })
        val minimumRisk = when (capability) {
            OrionSkillCapability.REMINDER_CREATE,
            OrionSkillCapability.REMINDER_CANCEL,
            OrionSkillCapability.MEMORY_SAVE_EXPLICIT,
            OrionSkillCapability.OPEN_APP -> OrionSkillRisk.LOCAL_CHANGE
            else -> OrionSkillRisk.READ_ONLY
        }
        require(risk.ordinal >= minimumRisk.ordinal) {
            "Skill risk cannot be lower than the capability's minimum risk."
        }
    }
}

data class OrionSkillInvocation(
    val skillId: String,
    val arguments: Map<String, String> = emptyMap(),
    val requestId: String = UUID.randomUUID().toString()
) {
    init {
        require(skillId.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
        require(requestId.matches(Regex("[A-Za-z0-9_.:-]{8,100}")))
        require(arguments.size <= 16)
        require(arguments.all { (key, value) ->
            key.matches(Regex("[a-z][a-z0-9_]{0,39}")) && value.length <= 1200
        })
    }
}

sealed class OrionSkillMatch {
    data class Unique(val skill: OrionSkillDefinition) : OrionSkillMatch()
    data class Ambiguous(val skills: List<OrionSkillDefinition>) : OrionSkillMatch()
    data object None : OrionSkillMatch()
}

/** Deterministic phrase matcher. It never executes a skill and never guesses through ambiguity. */
class OrionSkillRegistry(definitions: List<OrionSkillDefinition>) {
    private val byId: Map<String, OrionSkillDefinition>

    init {
        require(definitions.size <= 256)
        require(definitions.map { it.id }.distinct().size == definitions.size)
        byId = definitions.associateBy { it.id }
    }

    fun get(id: String): OrionSkillDefinition? = byId[id]?.takeIf { it.enabled }

    fun match(phrase: String): OrionSkillMatch {
        val normalized = VoiceActivationPolicy.normalize(phrase)
        if (normalized.isBlank()) return OrionSkillMatch.None
        val matches = byId.values.filter { skill ->
            skill.enabled && skill.triggers.any { VoiceActivationPolicy.normalize(it) == normalized }
        }
        return when (matches.size) {
            0 -> OrionSkillMatch.None
            1 -> OrionSkillMatch.Unique(matches.single())
            else -> OrionSkillMatch.Ambiguous(matches)
        }
    }

    fun all(): List<OrionSkillDefinition> = byId.values.sortedBy { it.id }
}

fun interface OrionSkillExecutor {
    /** Implementations must dispatch only the typed capability and validate capability-specific arguments. */
    fun execute(skill: OrionSkillDefinition, invocation: OrionSkillInvocation): OrionSkillExecution
}

fun interface OrionSkillPermission {
    /** Must represent an explicit, currently valid user grant for this capability. */
    fun isGranted(capability: OrionSkillCapability): Boolean
}

sealed class OrionSkillExecution {
    data class Success(val message: String) : OrionSkillExecution()
    data class Failure(val code: String, val message: String) : OrionSkillExecution()
}

sealed class OrionSkillRequestResult {
    data class NeedsConfirmation(val actionId: String, val description: String) : OrionSkillRequestResult()
    data class Completed(val result: OrionSkillExecution) : OrionSkillRequestResult()
    data class Rejected(val reason: String) : OrionSkillRequestResult()
}

/**
 * Central execution gate. Non-read-only actions require a current capability grant and
 * a one-shot explicit confirmation. This coordinator never invokes arbitrary commands.
 */
class OrionSkillExecutionCoordinator(
    private val registry: OrionSkillRegistry,
    private val executor: OrionSkillExecutor,
    private val permission: OrionSkillPermission,
    private val confirmationGate: VoiceActionConfirmationGate = VoiceActionConfirmationGate()
) {
    private val pending = LinkedHashMap<String, OrionSkillInvocation>()
    private val completedRequestIds = LinkedHashSet<String>()

    @Synchronized
    fun request(invocation: OrionSkillInvocation): OrionSkillRequestResult {
        val skill = registry.get(invocation.skillId)
            ?: return OrionSkillRequestResult.Rejected("SKILL_UNAVAILABLE")
        if (invocation.requestId in completedRequestIds) {
            return OrionSkillRequestResult.Rejected("DUPLICATE_REQUEST")
        }
        if (!runCatching { permission.isGranted(skill.capability) }.getOrDefault(false)) {
            return OrionSkillRequestResult.Rejected("PERMISSION_REQUIRED")
        }
        if (skill.risk == OrionSkillRisk.READ_ONLY) {
            return run(skill, invocation)
        }
        // A single pending confirmation is intentional: a new request invalidates the old one.
        pending.clear()
        val actionId = UUID.randomUUID().toString()
        val description = "Autoriser « ${skill.name} » ?"
        confirmationGate.request(actionId, description)
        pending[actionId] = invocation
        return OrionSkillRequestResult.NeedsConfirmation(actionId, description)
    }

    @Synchronized
    fun resolveConfirmation(spokenText: String): OrionSkillRequestResult {
        val gateResult = confirmationGate.resolve(spokenText)
        if (gateResult.status != VoiceActionConfirmationGate.Status.CONFIRMED) {
            if (gateResult.status in setOf(
                    VoiceActionConfirmationGate.Status.CANCELLED,
                    VoiceActionConfirmationGate.Status.EXPIRED,
                    VoiceActionConfirmationGate.Status.NO_PENDING
                )) pending.clear()
            return OrionSkillRequestResult.Rejected("CONFIRMATION_${gateResult.status.name}")
        }
        val actionId = gateResult.actionId ?: return OrionSkillRequestResult.Rejected("INVALID_CONFIRMATION")
        val invocation = pending.remove(actionId)
            ?: return OrionSkillRequestResult.Rejected("PENDING_ACTION_NOT_FOUND")
        val skill = registry.get(invocation.skillId)
            ?: return OrionSkillRequestResult.Rejected("SKILL_UNAVAILABLE")
        // Permissions are rechecked at the moment of execution, not only at request time.
        if (!runCatching { permission.isGranted(skill.capability) }.getOrDefault(false)) {
            return OrionSkillRequestResult.Rejected("PERMISSION_REVOKED")
        }
        return run(skill, invocation)
    }

    @Synchronized
    fun hasPendingConfirmation(): Boolean = confirmationGate.hasPending() && pending.isNotEmpty()

    @Synchronized
    fun cancelPending() {
        pending.clear()
        confirmationGate.cancelAll()
    }

    private fun run(skill: OrionSkillDefinition, invocation: OrionSkillInvocation): OrionSkillRequestResult {
        if (invocation.requestId in completedRequestIds) {
            return OrionSkillRequestResult.Rejected("DUPLICATE_REQUEST")
        }
        val result = runCatching { executor.execute(skill, invocation) }
            .getOrElse { OrionSkillExecution.Failure("EXECUTION_ERROR", "L'action n'a pas pu être exécutée.") }
        completedRequestIds.add(invocation.requestId)
        while (completedRequestIds.size > 512) completedRequestIds.remove(completedRequestIds.first())
        return OrionSkillRequestResult.Completed(result)
    }
}

/** Automatic routines are restricted to read-only skills; changes need a foreground confirmation. */
data class OrionAutomationRule(
    val id: String,
    val skillId: String,
    val enabled: Boolean,
    val intervalMinutes: Long,
    val createdAtEpochMillis: Long,
    val lastRunEpochMillis: Long? = null
)

object OrionAutomationPolicy {
    fun validate(rule: OrionAutomationRule, skill: OrionSkillDefinition?, nowEpochMillis: Long): List<String> {
        val errors = mutableListOf<String>()
        if (!rule.id.matches(Regex("[a-zA-Z0-9_.-]{1,64}"))) errors += "Identifiant de routine invalide."
        if (skill == null || !skill.enabled || skill.id != rule.skillId) errors += "Compétence absente ou désactivée."
        else if (skill.risk != OrionSkillRisk.READ_ONLY) errors += "Une routine automatique ne peut exécuter qu'une compétence en lecture seule."
        if (rule.intervalMinutes !in 15L..(365L * 24L * 60L)) errors += "Intervalle hors limites (15 minutes à un an)."
        if (rule.createdAtEpochMillis <= 0L || rule.createdAtEpochMillis > nowEpochMillis) errors += "Date de création invalide."
        if (rule.lastRunEpochMillis?.let { it < rule.createdAtEpochMillis || it > nowEpochMillis } == true) errors += "Date de dernière exécution incohérente."
        return errors
    }

    fun isDue(rule: OrionAutomationRule, skill: OrionSkillDefinition?, nowEpochMillis: Long): Boolean {
        if (!rule.enabled || validate(rule, skill, nowEpochMillis).isNotEmpty()) return false
        val anchor = maxOf(rule.createdAtEpochMillis, rule.lastRunEpochMillis ?: rule.createdAtEpochMillis)
        return nowEpochMillis >= anchor && nowEpochMillis - anchor >= rule.intervalMinutes * 60_000L
    }
}


/** Conservative built-in catalogue. Platform adapters decide which capabilities are actually available. */
object OrionBuiltinSkills {
    fun definitions(): List<OrionSkillDefinition> = listOf(
        OrionSkillDefinition("memory.search", 1, "Consulter la mémoire", "Recherche dans la mémoire autorisée.",
            setOf("cherche dans ma mémoire", "que sais-tu de mes notes"), OrionSkillCapability.MEMORY_SEARCH, OrionSkillRisk.READ_ONLY),
        OrionSkillDefinition("web.search", 1, "Rechercher sur le Web", "Recherche Web explicite.",
            setOf("recherche sur le web", "cherche sur internet"), OrionSkillCapability.WEB_SEARCH, OrionSkillRisk.READ_ONLY),
        OrionSkillDefinition("document.read_selected", 1, "Lire un document sélectionné", "Lit uniquement le document choisi par l'utilisateur.",
            setOf("lis le document sélectionné", "résume le document choisi"), OrionSkillCapability.DOCUMENT_READ_SELECTED, OrionSkillRisk.READ_ONLY),
        OrionSkillDefinition("reminder.create", 1, "Créer un rappel", "Crée un rappel local après confirmation.",
            setOf("crée un rappel", "rappelle-moi"), OrionSkillCapability.REMINDER_CREATE, OrionSkillRisk.LOCAL_CHANGE),
        OrionSkillDefinition("reminder.cancel", 1, "Annuler un rappel", "Annule un rappel local après confirmation.",
            setOf("annule mon rappel", "supprime ce rappel"), OrionSkillCapability.REMINDER_CANCEL, OrionSkillRisk.LOCAL_CHANGE),
        OrionSkillDefinition("memory.save_explicit", 1, "Enregistrer en mémoire", "Enregistre uniquement le contenu explicitement choisi.",
            setOf("enregistre ceci en mémoire", "mémorise cette information"), OrionSkillCapability.MEMORY_SAVE_EXPLICIT, OrionSkillRisk.LOCAL_CHANGE),
        OrionSkillDefinition("model.status", 1, "État du moteur IA", "Affiche l'état du modèle local.",
            setOf("état du moteur ia", "quel modèle est chargé"), OrionSkillCapability.MODEL_STATUS, OrionSkillRisk.READ_ONLY),
        OrionSkillDefinition("device.status", 1, "État de l'appareil", "Affiche les capacités disponibles.",
            setOf("état de l'appareil", "informations système"), OrionSkillCapability.DEVICE_STATUS, OrionSkillRisk.READ_ONLY),
        OrionSkillDefinition("voice.speak", 1, "Lire un texte à voix haute", "Synthèse vocale à la demande.",
            setOf("lis ceci à voix haute", "prononce ce texte"), OrionSkillCapability.SPEAK_TEXT, OrionSkillRisk.READ_ONLY),
        OrionSkillDefinition("app.open", 1, "Ouvrir une application", "Ouvre une application choisie explicitement.",
            setOf("ouvre une application"), OrionSkillCapability.OPEN_APP, OrionSkillRisk.LOCAL_CHANGE)
    )

    fun registry(): OrionSkillRegistry = OrionSkillRegistry(definitions())
}
