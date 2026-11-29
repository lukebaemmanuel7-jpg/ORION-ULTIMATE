package com.orion.assistant.core

/** Entrée de catalogue : la taille et la compatibilité doivent provenir de métadonnées vérifiées. */
data class ModelRuntimeCandidate(
    val id: String,
    val fileBytes: Long,
    val contextTokens: Int,
    val qualityRank: Int = 0,
    val supportedPlatforms: Set<String> = setOf("ANDROID", "WINDOWS", "LINUX")
)

data class ModelBrokerDecision(
    val selected: ModelRuntimeCandidate?,
    val assessment: ModelLoadAssessment?,
    val reason: String
)

/** Sélectionne le meilleur candidat qui respecte les capacités mesurées de l'appareil. */
object AdaptiveModelBroker {
    fun choose(profile: RuntimeCapabilityProfile, candidates: List<ModelRuntimeCandidate>): ModelBrokerDecision {
        if (candidates.isEmpty()) return ModelBrokerDecision(null, null, "Aucun modèle candidat n'est enregistré.")
        val platform = profile.platform.uppercase()
        val compatible = candidates.filter {
            it.supportedPlatforms.any { supported -> supported.uppercase() == "ANY" || supported.uppercase() == platform }
        }
        if (compatible.isEmpty()) return ModelBrokerDecision(null, null, "Aucun modèle n'est compatible avec cette plateforme.")
        val assessed = compatible.map { candidate ->
            candidate to AdaptiveResourcePolicy.assessModelLoad(profile, candidate.fileBytes, candidate.contextTokens)
        }
        val best = assessed.filter { it.second.allowed }
            .sortedWith(compareByDescending<Pair<ModelRuntimeCandidate, ModelLoadAssessment>> { it.first.qualityRank }
                .thenBy { it.second.estimatedRequiredBytes })
            .firstOrNull()
        return if (best == null) {
            ModelBrokerDecision(null, assessed.firstOrNull()?.second, "Aucun modèle ne respecte le budget mémoire et thermique actuel.")
        } else {
            ModelBrokerDecision(best.first, best.second, "Modèle sélectionné selon la compatibilité et le budget de ressources.")
        }
    }
}
