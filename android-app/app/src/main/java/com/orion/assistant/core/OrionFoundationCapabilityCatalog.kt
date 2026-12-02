package com.orion.assistant.core

enum class OrionFoundationCapabilityStatus {
    AUDIT_REQUIRED, PARTIAL, IMPLEMENTED, TESTED, VALIDATED_ON_DEVICE
}

data class OrionFoundationCapability(
    val id: String,
    val phase: Int,
    val number: Int,
    val name: String,
    val module: String,
    val status: OrionFoundationCapabilityStatus = OrionFoundationCapabilityStatus.AUDIT_REQUIRED
)

/**
 * Canonical first-pillar requirements imported from the approved specification.
 * Catalog presence is traceability, never proof of runtime support.
 */
object OrionFoundationCapabilityCatalog {
    // PARTIAL means a relevant code path exists but the full behaviour is not
    // yet demonstrated end-to-end. No entry is promoted to TESTED here.
    private val partialPhaseOne = setOf(
        1, 2, 3, 4, 5, 6, 7, 8, 9,
        12, 13, 14, 15, 16, 17, 18, 19, 20,
        31, 32, 35, 40, 41, 42, 43, 44, 45, 46, 47
    )
    private val partialPhaseTwo = (1..12).toSet() + 14

    private val phaseOneNames = listOf(
        "Compréhension du langage naturel",
        "Compréhension des phrases complexes",
        "Compréhension des synonymes et formulations équivalentes",
        "Compréhension du langage familier",
        "Interprétation des fautes de frappe et de langue",
        "Compréhension des instructions complexes",
        "Reconnaissance de l'intention d'une demande",
        "Compréhension des demandes implicites",
        "Interprétation du sens d'une phrase selon son contexte",
        "Compréhension de plusieurs langues",
        "Traduction entre différentes langues",
        "Conservation du contexte d'une conversation",
        "Prise en compte des messages précédents",
        "Compréhension des références aux éléments précédents",
        "Maintien du sujet d'une conversation",
        "Gestion des changements de sujet",
        "Suivi des conversations longues",
        "Adaptation des réponses au contexte",
        "Prise en compte des instructions et préférences mémorisées",
        "Demande de précisions lorsque nécessaire",
        "Raisonnement logique",
        "Raisonnement en plusieurs étapes",
        "Résolution de problèmes",
        "Décomposition de problèmes complexes",
        "Analyse de situations",
        "Comparaison de plusieurs possibilités",
        "Identification des relations entre différents éléments",
        "Formulation et examen d'hypothèses",
        "Raisonnement causal",
        "Vérification de la cohérence d'une réponse",
        "Détection de contradictions",
        "Révision d'une réponse après réception de nouvelles informations",
        "Production de réponses structurées",
        "Explication de concepts complexes",
        "Adaptation du niveau de détail",
        "Présentation de plusieurs solutions",
        "Présentation des avantages et inconvénients",
        "Formulation de recommandations",
        "Justification des recommandations",
        "Reconnaissance des limites de ses connaissances",
        "Reconnaissance de l'incertitude",
        "Correction des erreurs détectées",
        "Adaptation de la profondeur du raisonnement selon la demande",
        "Réponses rapides aux demandes simples",
        "Réflexion approfondie sur les problèmes complexes",
        "Gestion de plusieurs consignes simultanées",
        "Gestion de demandes comportant plusieurs objectifs",
        "Adaptation du style de communication",
        "Adaptation aux connaissances de l'interlocuteur",
        "Amélioration d'une réponse à partir des corrections reçues"
    )

    private val phaseTwoNames = listOf(
        "Compréhension du langage naturel",
        "Compréhension contextuelle",
        "Reconnaissance des intentions et formulations",
        "Gestion des conversations longues",
        "Raisonnement et résolution de problèmes",
        "Analyse des situations complexes",
        "Comparaison de plusieurs solutions",
        "Argumentation et explication",
        "Détection des contradictions",
        "Autocorrection",
        "Réflexion adaptative",
        "Questions de clarification",
        "Initiatives et suggestions pertinentes",
        "Gestion de demandes multiples"
    )

    val required: List<OrionFoundationCapability> = buildList {
        phaseOneNames.forEachIndexed { index, name ->
            val number = index + 1
            val module = when (number) {
                in 1..11 -> "language"
                in 12..20 -> "context"
                in 21..32 -> "reasoning"
                in 33..42 -> "response"
                in 43..47 -> "reasoning"
                else -> "adaptation"
            }
            add(OrionFoundationCapability(
                id = "intelligence.2_1.%02d".format(number),
                phase = 1, number = number, name = name, module = module,
                status = if (number in partialPhaseOne) OrionFoundationCapabilityStatus.PARTIAL
                    else OrionFoundationCapabilityStatus.AUDIT_REQUIRED
            ))
        }
        phaseTwoNames.forEachIndexed { index, name ->
            add(OrionFoundationCapability(
                id = "intelligence.2_1.phase2.%02d".format(index + 1),
                phase = 2, number = index + 1, name = name, module = "core_intelligence",
                status = if (index + 1 in partialPhaseTwo) OrionFoundationCapabilityStatus.PARTIAL
                    else OrionFoundationCapabilityStatus.AUDIT_REQUIRED
            ))
        }
    }

    val phaseOne: List<OrionFoundationCapability>
        get() = required.filter { it.phase == 1 }

    val phaseTwo: List<OrionFoundationCapability>
        get() = required.filter { it.phase == 2 }

    fun find(id: String): OrionFoundationCapability? =
        required.firstOrNull { it.id == id }

    init {
        require(phaseOne.size == 50)
        require(phaseTwo.size == 14)
        require(required.map { it.id }.distinct().size == required.size)
    }
}

/** CORE-facing access to the installed foundation requirements. */
fun OrionCore.foundationCapabilities(): List<OrionFoundationCapability> =
    OrionFoundationCapabilityCatalog.required
