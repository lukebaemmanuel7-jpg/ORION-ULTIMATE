package com.orion.assistant.core

/**
 * Métadonnées vérifiables d'un modèle local ou distant.
 * Une entrée non installée ou non validée reste visible dans le catalogue,
 * mais ne peut jamais être choisie pour une exécution.
 */
enum class ModelTask {
    GENERAL_CHAT, REASONING, CODING, TRANSLATION, SUMMARIZATION,
    VISION, AUDIO, EMBEDDINGS
}

enum class ModelIntegrity {
    UNVERIFIED, HEADER_VALIDATED, CHECKSUM_VERIFIED
}

data class ModelCatalogEntry(
    val id: String,
    val displayName: String,
    val family: String,
    val parameterCountBillions: Double,
    val quantization: String,
    val fileName: String,
    val fileBytes: Long,
    val maxContextTokens: Int,
    val recommendedMinRamBytes: Long,
    val supportedPlatforms: Set<String>,
    val supportedArchitectures: Set<String>,
    val runtimeBackend: String,
    val tasks: Set<ModelTask>,
    val qualityRank: Int,
    val licenseId: String,
    val sourceUri: String,
    val installed: Boolean,
    val integrity: ModelIntegrity,
    val sha256: String? = null
) {
    init {
        require(ID_PATTERN.matches(id)) { "Identifiant de modèle invalide." }
        require(displayName.isNotBlank() && family.isNotBlank()) { "Nom et famille du modèle obligatoires." }
        require(parameterCountBillions >= 0.0 && parameterCountBillions.isFinite() &&
            (parameterCountBillions > 0.0 || family.equals("unknown", ignoreCase = true))) {
            "Nombre de paramètres invalide ou inconnu sans famille unknown."
        }
        require(quantization.isNotBlank()) { "Quantification inconnue." }
        require(fileName.isNotBlank() && !fileName.contains('/') && !fileName.contains('\\')) {
            "Le nom du fichier doit être un nom simple, sans chemin."
        }
        require(fileBytes >= 8L) { "Taille de modèle invalide." }
        require(maxContextTokens in 256..131072) { "Contexte maximal hors limites." }
        require(recommendedMinRamBytes >= 0L) { "RAM recommandée invalide." }
        require(supportedPlatforms.isNotEmpty() && supportedArchitectures.isNotEmpty()) {
            "Plateformes et architectures prises en charge obligatoires."
        }
        require(runtimeBackend.isNotBlank() && tasks.isNotEmpty()) { "Backend et spécialités obligatoires." }
        require(licenseId.isNotBlank() &&
            (sourceUri.startsWith("https://") || sourceUri == "local://orion-import")) {
            "Licence et provenance HTTPS (ou import local explicitement identifié) obligatoires."
        }
        if (sha256 != null) require(SHA256_PATTERN.matches(sha256)) { "Empreinte SHA-256 invalide." }
        if (integrity == ModelIntegrity.CHECKSUM_VERIFIED) {
            require(sha256 != null) { "Une validation par checksum exige une empreinte SHA-256." }
        }
    }

    companion object {
        private val ID_PATTERN = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{1,79}")
        private val SHA256_PATTERN = Regex("[a-fA-F0-9]{64}")
    }
}

data class ModelCatalogRequest(
    val task: ModelTask,
    val contextTokens: Int,
    val runtimeBackend: String
) {
    init {
        require(contextTokens in 256..131072) { "Contexte demandé hors limites." }
        require(runtimeBackend.isNotBlank()) { "Backend d'exécution obligatoire." }
    }
}

data class ModelCatalogSelection(
    val entry: ModelCatalogEntry?,
    val assessment: ModelLoadAssessment?,
    val reason: String
)

/**
 * Catalogue déterministe. Il ne télécharge, n'installe et ne charge aucun modèle.
 * La sélection exige une entrée installée, validée, compatible et adaptée à la tâche.
 */
class ModelCatalog(entries: Collection<ModelCatalogEntry>) {
    private val entriesById: Map<String, ModelCatalogEntry>

    init {
        val duplicateIds = entries.groupBy { it.id }.filterValues { it.size > 1 }.keys
        require(duplicateIds.isEmpty()) { "Identifiants de modèles dupliqués : ${duplicateIds.joinToString()}." }
        entriesById = entries.associateBy { it.id }.toMap()
    }

    fun all(): List<ModelCatalogEntry> = entriesById.values.sortedBy { it.id }

    fun find(id: String): ModelCatalogEntry? = entriesById[id]

    fun select(profile: RuntimeCapabilityProfile, request: ModelCatalogRequest): ModelCatalogSelection {
        val architecture = profile.cpuArchitecture.trim().lowercase()
        val platform = profile.platform.trim().uppercase()
        val backend = request.runtimeBackend.trim().lowercase()

        val eligible = entriesById.values.filter { entry ->
            entry.installed &&
                entry.integrity != ModelIntegrity.UNVERIFIED &&
                request.task in entry.tasks &&
                request.contextTokens <= entry.maxContextTokens &&
                entry.runtimeBackend.equals(backend, ignoreCase = true) &&
                entry.supportedPlatforms.any { it.equals(platform, ignoreCase = true) || it.equals("ANY", true) } &&
                entry.supportedArchitectures.any { it.equals(architecture, ignoreCase = true) || it.equals("ANY", true) } &&
                (entry.recommendedMinRamBytes == 0L ||
                    (profile.hasKnownRam && profile.totalRamBytes >= entry.recommendedMinRamBytes))
        }
        if (eligible.isEmpty()) {
            return ModelCatalogSelection(
                null, null,
                "Aucun modèle installé, validé et compatible avec la tâche, la plateforme, l'architecture et le backend."
            )
        }

        val candidates = eligible.map { entry ->
            ModelRuntimeCandidate(
                id = entry.id,
                fileBytes = entry.fileBytes,
                contextTokens = request.contextTokens,
                qualityRank = entry.qualityRank,
                supportedPlatforms = entry.supportedPlatforms
            )
        }
        val decision = AdaptiveModelBroker.choose(profile, candidates)
        val selected = decision.selected?.let { chosen -> eligible.firstOrNull { it.id == chosen.id } }
        return ModelCatalogSelection(selected, decision.assessment, decision.reason)
    }
}
