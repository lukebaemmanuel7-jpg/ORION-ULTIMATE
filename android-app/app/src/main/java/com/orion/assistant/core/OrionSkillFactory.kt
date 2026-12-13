package com.orion.assistant.core

enum class OrionSkillState { DRAFT, ACTIVE, DISABLED }

data class OrionSkillStep(
    val capabilityId: String,
    val arguments: Map<String, String> = emptyMap()
)

data class OrionManagedSkillDefinition(
    val id: String,
    val version: Int,
    val title: String,
    val description: String,
    val steps: List<OrionSkillStep>,
    val state: OrionSkillState = OrionSkillState.DRAFT,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class OrionSkillStepResult(
    val capabilityId: String,
    val status: OrionCapabilityStatus,
    val message: String
)

data class OrionSkillExecutionResult(
    val skillId: String,
    val version: Int,
    val success: Boolean,
    val steps: List<OrionSkillStepResult>
)

interface OrionSkillStore {
    fun find(id: String, version: Int): OrionManagedSkillDefinition?
    fun latest(id: String): OrionManagedSkillDefinition?
    fun list(): List<OrionManagedSkillDefinition>
    fun save(definition: OrionManagedSkillDefinition)
}

/** In-memory adapter for tests. Android hosts should inject encrypted persistence. */
class InMemoryOrionSkillStore : OrionSkillStore {
    private val definitions = linkedMapOf<Pair<String, Int>, OrionManagedSkillDefinition>()

    @Synchronized override fun find(id: String, version: Int) = definitions[id to version]
    @Synchronized override fun latest(id: String) =
        definitions.values.filter { it.id == id }.maxByOrNull { it.version }
    @Synchronized override fun list() = definitions.values.toList()
    @Synchronized override fun save(definition: OrionManagedSkillDefinition) {
        definitions[definition.id to definition.version] = definition
    }
}

/**
 * Controlled skill composition. Skills are declarative sequences of already
 * installed, non-destructive CORE capabilities; no generated source code is
 * compiled, imported, evaluated or executed inside the application process.
 */
class OrionSkillFactory(
    private val store: OrionSkillStore = InMemoryOrionSkillStore(),
    private val maxSteps: Int = 12,
    private val maxArgumentsPerStep: Int = 16,
    private val maxArgumentCharacters: Int = 2_048
) {
    init {
        require(maxSteps in 1..12)
        require(maxArgumentsPerStep in 1..32)
        require(maxArgumentCharacters in 128..8_192)
    }

    fun propose(
        id: String,
        version: Int,
        title: String,
        description: String,
        steps: List<OrionSkillStep>,
        availableCapabilities: List<OrionCapabilityDescriptor>
    ): OrionManagedSkillDefinition {
        val cleanId = id.trim().lowercase()
        val cleanTitle = title.trim()
        val cleanDescription = description.trim()
        require(cleanId.matches(Regex("[a-z][a-z0-9_-]{1,47}"))) { "Identifiant de compétence invalide." }
        require(version > 0 && (store.latest(cleanId)?.version ?: 0) < version) {
            "La version doit être supérieure à la dernière version enregistrée."
        }
        require(cleanTitle.isNotEmpty() && cleanTitle.length <= 120) { "Titre de compétence invalide." }
        require(cleanDescription.isNotEmpty() && cleanDescription.length <= 1_000) {
            "Description de compétence invalide."
        }
        require(steps.isNotEmpty() && steps.size <= maxSteps) { "Nombre d'étapes invalide." }
        val installed = availableCapabilities.associateBy { it.id }
        steps.forEach { step ->
            val descriptor = installed[step.capabilityId]
                ?: throw IllegalArgumentException("Capacité absente : ${step.capabilityId}")
            require(!descriptor.destructive) {
                "Une compétence ne peut pas intégrer directement une capacité destructive."
            }
            require(!step.capabilityId.startsWith("skills.")) {
                "La récursion entre compétences est interdite."
            }
            require(step.arguments.size <= maxArgumentsPerStep) { "Trop d'arguments dans une étape." }
            require(step.arguments.all { (key, value) ->
                key.isNotBlank() && key.length <= 128 && value.length <= maxArgumentCharacters
            }) { "Arguments de compétence invalides." }
        }
        // Pass every constructor field explicitly. This avoids relying on the
        // Kotlin synthetic default-argument constructor across the app/test APK
        // boundary, where Android instrumentation previously raised
        // NoSuchMethodError despite a successful compile.
        val definition = OrionManagedSkillDefinition(
            id = cleanId,
            version = version,
            title = cleanTitle,
            description = cleanDescription,
            steps = steps.map { it.copy(arguments = it.arguments.toMap()) },
            state = OrionSkillState.DRAFT,
            createdAtMillis = System.currentTimeMillis()
        )
        store.save(definition)
        return definition
    }

    fun activate(id: String, version: Int, approvedByUser: Boolean): OrionManagedSkillDefinition {
        require(approvedByUser) { "Une approbation explicite est requise pour activer cette compétence." }
        val draft = store.find(id, version) ?: throw IllegalArgumentException("Version de compétence inconnue.")
        require(draft.state == OrionSkillState.DRAFT) { "Seule une proposition peut être activée." }
        return draft.copy(state = OrionSkillState.ACTIVE).also(store::save)
    }

    fun disable(id: String, version: Int, approvedByUser: Boolean): OrionManagedSkillDefinition {
        require(approvedByUser) { "Une approbation explicite est requise pour désactiver cette compétence." }
        val current = store.find(id, version) ?: throw IllegalArgumentException("Version de compétence inconnue.")
        require(current.state == OrionSkillState.ACTIVE) { "La compétence n'est pas active." }
        return current.copy(state = OrionSkillState.DISABLED).also(store::save)
    }

    /** Creates a new version from a previous definition; history is retained. */
    fun rollback(id: String, targetVersion: Int, approvedByUser: Boolean): OrionManagedSkillDefinition {
        require(approvedByUser) { "Une approbation explicite est requise pour restaurer une version." }
        val target = store.find(id, targetVersion)
            ?: throw IllegalArgumentException("Version de restauration inconnue.")
        val latestVersion = store.latest(id)?.version ?: targetVersion
        require(targetVersion < latestVersion) { "La version demandée est déjà la plus récente." }
        val nextVersion = latestVersion + 1
        return target.copy(
            version = nextVersion,
            state = OrionSkillState.ACTIVE,
            createdAtMillis = System.currentTimeMillis()
        ).also(store::save)
    }

    fun run(id: String, registry: OrionCapabilityRegistry): OrionSkillExecutionResult {
        val skill = store.list()
            .filter { it.id == id && it.state == OrionSkillState.ACTIVE }
            .maxByOrNull { it.version }
            ?: throw IllegalArgumentException("Aucune version active de cette compétence.")
        val results = mutableListOf<OrionSkillStepResult>()
        for (step in skill.steps) {
            val descriptor = registry.available().firstOrNull { it.id == step.capabilityId }
            if (descriptor == null || descriptor.destructive || step.capabilityId.startsWith("skills.")) {
                results += OrionSkillStepResult(
                    step.capabilityId, OrionCapabilityStatus.PERMISSION_DENIED,
                    "Capacité absente ou interdite dans une compétence."
                )
                break
            }
            val result = registry.execute(
                OrionCapabilityRequest(step.capabilityId, step.arguments)
            )
            results += OrionSkillStepResult(step.capabilityId, result.status, result.message)
            if (result.status != OrionCapabilityStatus.SUCCESS) break
        }
        return OrionSkillExecutionResult(
            skillId = skill.id,
            version = skill.version,
            success = results.size == skill.steps.size &&
                results.all { it.status == OrionCapabilityStatus.SUCCESS },
            steps = results.toList()
        )
    }

    fun list(): List<OrionManagedSkillDefinition> = store.list()
}

/** CORE gate for skill activation and execution. Each nested capability still checks its own grants. */
object OrionSkillFactoryCapabilities {
    const val LIST_ID = "skills.list"
    const val PROPOSE_ID = "skills.propose"
    const val ACTIVATE_ID = "skills.activate"
    const val DISABLE_ID = "skills.disable"
    const val ROLLBACK_ID = "skills.rollback"
    const val RUN_ID = "skills.run"

    fun register(
        registry: OrionCapabilityRegistry,
        factory: OrionSkillFactory
    ): Map<String, Boolean> = mapOf(
        PROPOSE_ID to registry.register(
            OrionCapabilityDescriptor(
                PROPOSE_ID,
                "Proposer une compétence déclarative",
                requiredPermissions = setOf(OrionCapabilityPermission.WRITE_MEMORY)
            )
        ) { args ->
            val count = required(args, "step_count").toInt()
            require(count in 1..12) { "Nombre d'étapes invalide." }
            val steps = (0 until count).map { index ->
                val prefix = "step_${index}_arg_"
                val stepArguments = args.filterKeys { it.startsWith(prefix) }
                    .mapKeys { (key, _) -> key.removePrefix(prefix) }
                OrionSkillStep(
                    capabilityId = required(args, "step_${index}_capability"),
                    arguments = stepArguments
                )
            }
            val skill = factory.propose(
                id = required(args, "id"),
                version = required(args, "version").toInt(),
                title = required(args, "title"),
                description = required(args, "description"),
                steps = steps,
                availableCapabilities = registry.available()
            )
            mapOf("id" to skill.id, "version" to skill.version.toString(), "state" to skill.state.name)
        },
        LIST_ID to registry.register(
            OrionCapabilityDescriptor(
                LIST_ID,
                "Lister les compétences ORION",
                requiredPermissions = setOf(OrionCapabilityPermission.READ_MEMORY)
            )
        ) {
            val skills = factory.list()
            mapOf(
                "count" to skills.size.toString(),
                "returned_count" to skills.take(100).size.toString(),
                "skills" to skills.take(100).joinToString(";") { "${it.id}@${it.version}:${it.state.name}" }
            )
        },
        ACTIVATE_ID to registry.register(
            OrionCapabilityDescriptor(
                ACTIVATE_ID,
                "Activer une compétence après approbation",
                requiredPermissions = setOf(OrionCapabilityPermission.WRITE_MEMORY),
                destructive = true
            )
        ) { args ->
            val skill = factory.activate(
                required(args, "id"),
                required(args, "version").toInt(),
                approvedByUser = true
            )
            mapOf("id" to skill.id, "version" to skill.version.toString(), "state" to skill.state.name)
        },
        DISABLE_ID to registry.register(
            OrionCapabilityDescriptor(
                DISABLE_ID,
                "Désactiver une compétence",
                requiredPermissions = setOf(OrionCapabilityPermission.WRITE_MEMORY),
                destructive = true
            )
        ) { args ->
            val skill = factory.disable(
                required(args, "id"),
                required(args, "version").toInt(),
                approvedByUser = true
            )
            mapOf("id" to skill.id, "version" to skill.version.toString(), "state" to skill.state.name)
        },
        ROLLBACK_ID to registry.register(
            OrionCapabilityDescriptor(
                ROLLBACK_ID,
                "Restaurer une ancienne version de compétence",
                requiredPermissions = setOf(OrionCapabilityPermission.WRITE_MEMORY),
                destructive = true
            )
        ) { args ->
            val skill = factory.rollback(
                required(args, "id"),
                required(args, "target_version").toInt(),
                approvedByUser = true
            )
            mapOf("id" to skill.id, "version" to skill.version.toString(), "state" to skill.state.name)
        },
        RUN_ID to registry.register(
            OrionCapabilityDescriptor(
                RUN_ID,
                "Exécuter une compétence ORION",
                requiredPermissions = setOf(OrionCapabilityPermission.READ_MEMORY),
                destructive = true
            )
        ) { args ->
            val result = factory.run(required(args, "id"), registry)
            mapOf(
                "id" to result.skillId,
                "version" to result.version.toString(),
                "success" to result.success.toString(),
                "completed_steps" to result.steps.size.toString(),
                "step_results" to result.steps.joinToString(";") {
                    "${it.capabilityId}=${it.status.name}"
                }
            )
        }
    )

    private fun required(args: Map<String, String>, key: String): String =
        args[key]?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Paramètre obligatoire absent : $key")
}
