package com.orion.assistant.core

enum class OrionExecutionTarget { LOCAL, REMOTE_PENDING_APPROVAL, UNAVAILABLE }

data class OrionNodeCandidate(
    val nodeId: String,
    val profile: RuntimeCapabilityProfile,
    val reachable: Boolean,
    val paired: Boolean
)

data class OrionExecutionPlan(
    val target: OrionExecutionTarget,
    val nodeId: String?,
    val requiresUserApproval: Boolean,
    val reason: String
)

/**
 * Planificateur sans effets de bord : ne découvre aucun appareil, n'ouvre aucune connexion
 * et ne transfère aucune donnée. Tout traitement distant attend une approbation explicite.
 */
object NodeFederationPlanner {
    fun plan(
        localProfile: RuntimeCapabilityProfile,
        model: ModelRuntimeCandidate,
        remoteNodes: List<OrionNodeCandidate> = emptyList()
    ): OrionExecutionPlan {
        val localDecision = AdaptiveModelBroker.choose(localProfile, listOf(model))
        if (localDecision.selected != null) {
            return OrionExecutionPlan(
                OrionExecutionTarget.LOCAL, null, false,
                "Le nœud local respecte le budget de ressources."
            )
        }

        val remote = remoteNodes.asSequence()
            .filter { it.reachable && it.paired }
            .map { node -> node to AdaptiveModelBroker.choose(node.profile, listOf(model)) }
            .filter { it.second.selected != null }
            .sortedByDescending { it.first.profile.availableRamBytes }
            .firstOrNull()

        return if (remote != null) {
            OrionExecutionPlan(
                OrionExecutionTarget.REMOTE_PENDING_APPROVAL,
                remote.first.nodeId,
                true,
                "Un nœud appairé semble compatible. Approbation explicite requise avant tout partage ou transfert."
            )
        } else {
            OrionExecutionPlan(
                OrionExecutionTarget.UNAVAILABLE, null, false,
                localDecision.assessment?.reason ?: localDecision.reason
            )
        }
    }
}
