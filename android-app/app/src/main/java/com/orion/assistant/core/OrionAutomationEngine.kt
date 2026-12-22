package com.orion.assistant.core

/**
 * Platform-neutral automation policy. It never invokes a shell, subprocess,
 * arbitrary file path, package manager or URL. Actual side effects are delegated
 * to a platform adapter only after CORE permission and confirmation checks.
 */
enum class OrionAutomationAction {
    OPEN_ORION_SECTION,
    CREATE_LOCAL_NOTE,
    REFRESH_WATCHLIST,
    RUN_DIAGNOSTICS
}

data class OrionAutomationRequest(
    val action: OrionAutomationAction,
    val target: String = "",
    val title: String = "",
    val content: String = ""
)

data class OrionAutomationPlan internal constructor(
    val action: OrionAutomationAction,
    val target: String,
    val title: String,
    val content: String,
    val summary: String,
    val requiresConfirmation: Boolean,
    val requiredPermission: OrionCapabilityPermission?
)

data class OrionAutomationResult(
    val success: Boolean,
    val message: String,
    val details: Map<String, String> = emptyMap()
)

/** Android/desktop host adapter. Implementations must perform only the supplied typed action. */
fun interface OrionAutomationExecutor {
    fun execute(plan: OrionAutomationPlan): OrionAutomationResult
}

class OrionAutomationEngine(
    private val maxTitleCharacters: Int = 120,
    private val maxContentCharacters: Int = 4_000
) {
    init {
        require(maxTitleCharacters in 16..500)
        require(maxContentCharacters in 100..16_384)
    }

    fun preview(request: OrionAutomationRequest): OrionAutomationPlan {
        val target = request.target.trim()
        val title = request.title.trim()
        val content = request.content.trim()
        return when (request.action) {
            OrionAutomationAction.OPEN_ORION_SECTION -> {
                require(target in ALLOWED_SECTIONS) { "Cette section ORION n'est pas autorisée." }
                require(title.isEmpty() && content.isEmpty()) { "Paramètres superflus pour cette action." }
                OrionAutomationPlan(
                    request.action, target, "", "",
                    "Ouvrir la section ORION : $target",
                    requiresConfirmation = true,
                    requiredPermission = OrionCapabilityPermission.ORION_NAVIGATION
                )
            }
            OrionAutomationAction.CREATE_LOCAL_NOTE -> {
                require(target.isEmpty()) { "Chemin de fichier libre interdit." }
                require(title.isNotEmpty() && title.length <= maxTitleCharacters) {
                    "Titre de note absent ou trop long."
                }
                require(content.isNotEmpty() && content.length <= maxContentCharacters) {
                    "Contenu de note absent ou trop long."
                }
                OrionAutomationPlan(
                    request.action, "", title, content,
                    "Créer une note privée dans le stockage ORION.",
                    requiresConfirmation = true,
                    requiredPermission = OrionCapabilityPermission.WRITE_MEMORY
                )
            }
            OrionAutomationAction.REFRESH_WATCHLIST -> {
                require(target.isEmpty() && title.isEmpty() && content.isEmpty()) {
                    "Paramètres superflus pour le rafraîchissement de veille."
                }
                OrionAutomationPlan(
                    request.action, "", "", "",
                    "Demander au planificateur ORION de vérifier les veilles arrivées à échéance.",
                    requiresConfirmation = false,
                    requiredPermission = OrionCapabilityPermission.NETWORK
                )
            }
            OrionAutomationAction.RUN_DIAGNOSTICS -> {
                require(target.isEmpty() && title.isEmpty() && content.isEmpty()) {
                    "Paramètres superflus pour le diagnostic."
                }
                OrionAutomationPlan(
                    request.action, "", "", "",
                    "Exécuter les diagnostics locaux non destructifs d'ORION.",
                    requiresConfirmation = false,
                    requiredPermission = null
                )
            }
        }
    }

    fun execute(
        plan: OrionAutomationPlan,
        executor: OrionAutomationExecutor
    ): OrionAutomationResult = try {
        val verified = preview(
            OrionAutomationRequest(plan.action, plan.target, plan.title, plan.content)
        )
        require(verified == plan) { "Le plan d'automatisation a été altéré." }
        executor.execute(verified)
    } catch (error: Exception) {
        OrionAutomationResult(
            success = false,
            message = error.message?.take(240) ?: "Action refusée."
        )
    }

    private companion object {
        val ALLOWED_SECTIONS = setOf("home", "memory", "learning", "watchtower", "settings")
    }
}

/** Registers safe previews and separately permission-gated typed actions. */
object OrionAutomationCapabilities {
    const val PREVIEW_ID = "automation.preview"
    const val OPEN_SECTION_ID = "automation.open_section"
    const val CREATE_NOTE_ID = "automation.create_note"
    const val REFRESH_WATCHLIST_ID = "automation.refresh_watchlist"
    const val DIAGNOSTICS_ID = "automation.run_diagnostics"

    fun register(
        registry: OrionCapabilityRegistry,
        engine: OrionAutomationEngine,
        executor: OrionAutomationExecutor? = null
    ): Map<String, Boolean> {
        val results = linkedMapOf<String, Boolean>()
        results[PREVIEW_ID] = registry.register(
            OrionCapabilityDescriptor(
                id = PREVIEW_ID,
                title = "Prévisualiser une action d'automatisation ORION"
            )
        ) { args ->
            val action = OrionAutomationAction.valueOf(required(args, "action"))
            val plan = engine.preview(
                OrionAutomationRequest(
                    action = action,
                    target = args["target"].orEmpty(),
                    title = args["title"].orEmpty(),
                    content = args["content"].orEmpty()
                )
            )
            mapOf(
                "action" to plan.action.name,
                "summary" to plan.summary,
                "requires_confirmation" to plan.requiresConfirmation.toString(),
                "required_permission" to (plan.requiredPermission?.name ?: "NONE")
            )
        }

        if (executor != null) {
            results[OPEN_SECTION_ID] = registerExecution(
                registry, engine, executor, OPEN_SECTION_ID,
                "Ouvrir une section ORION", OrionCapabilityPermission.ORION_NAVIGATION, true,
                OrionAutomationAction.OPEN_ORION_SECTION
            )
            results[CREATE_NOTE_ID] = registerExecution(
                registry, engine, executor, CREATE_NOTE_ID,
                "Créer une note privée ORION", OrionCapabilityPermission.WRITE_MEMORY, true,
                OrionAutomationAction.CREATE_LOCAL_NOTE
            )
            results[REFRESH_WATCHLIST_ID] = registerExecution(
                registry, engine, executor, REFRESH_WATCHLIST_ID,
                "Rafraîchir la liste de veille ORION", OrionCapabilityPermission.NETWORK, false,
                OrionAutomationAction.REFRESH_WATCHLIST
            )
            results[DIAGNOSTICS_ID] = registry.register(
                OrionCapabilityDescriptor(
                    id = DIAGNOSTICS_ID,
                    title = "Lancer les diagnostics locaux non destructifs"
                )
            ) {
                val result = engine.execute(
                    engine.preview(OrionAutomationRequest(OrionAutomationAction.RUN_DIAGNOSTICS)),
                    executor
                )
                if (!result.success) throw IllegalStateException(result.message)
                result.details + ("message" to result.message)
            }
        }
        return results
    }

    private fun registerExecution(
        registry: OrionCapabilityRegistry,
        engine: OrionAutomationEngine,
        executor: OrionAutomationExecutor,
        id: String,
        title: String,
        permission: OrionCapabilityPermission,
        destructive: Boolean,
        action: OrionAutomationAction
    ): Boolean = registry.register(
        OrionCapabilityDescriptor(
            id = id,
            title = title,
            requiredPermissions = setOf(permission),
            destructive = destructive
        )
    ) { args ->
        val plan = engine.preview(
            OrionAutomationRequest(
                action = action,
                target = args["target"].orEmpty(),
                title = args["title"].orEmpty(),
                content = args["content"].orEmpty()
            )
        )
        val result = engine.execute(plan, executor)
        if (!result.success) throw IllegalStateException(result.message)
        result.details + ("message" to result.message)
    }

    private fun required(args: Map<String, String>, key: String): String =
        args[key]?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Paramètre obligatoire absent : $key")
}
