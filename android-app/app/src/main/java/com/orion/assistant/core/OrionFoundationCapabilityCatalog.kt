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
 * Canonical first-pillar requirements imported from the foundation.
 * Catalog presence is traceability, never proof of runtime support.
 */
object OrionFoundationCapabilityCatalog {
    private val phaseOneNames = listOf(
        "Compréhension du langage naturel",
        "Compréhension des phrases complexes",
        "Synonymes et formulations équivalentes",
        "Langage familier",
        "Tolérance aux fautes de frappe et de langue",
        "Compréhension d’instructions complexes",
        "Reconnaissance des intentions",
        "Compréhension des demandes implicites",
        "Interprétation contextuelle du sens",
        "Compréhension multilingue",
        "Traduction entre langues",
        "Conservation du contexte conversationnel",
        "Prise en compte des messages précédents",
        "Résolution des références implicites",
        "Suivi du sujet",
        "Gestion des changements de sujet",
        "Conversations longues",
        "Adaptation au contexte",
        "Préférences mémorisées",
        "Demandes de précisions",
        "Raisonnement logique",
        "Raisonnement en plusieurs étapes",
        "Résolution de problèmes",
        "Décomposition des problèmes",
        "Analyse de situations",
        "Comparaison de possibilités",
        "Identification des relations",
        "Formulation et examen d’hypothèses",
        "Raisonnement causal",
        "Vérification de cohérence",
        "Détection de contradictions",
        "Révision après nouvelles informations",
        "Réponses structurées",
        "Explication de concepts complexes",
        "Adaptation du niveau de détail",
        "Présentation de plusieurs solutions",
        "Avantages et inconvénients",
        "Recommandations",
        "Justification des recommandations",
        "Reconnaissance des limites",
        "Reconnaissance de l’incertitude",
        "Correction des erreurs détectées",
        "Profondeur adaptative",
        "Réponses rapides",
        "Analyse approfondie",
        "Gestion de plusieurs consignes",
        "Gestion de demandes multi-objectifs",
        "Adaptation du style",
        "Adaptation au niveau de connaissance",
        "Amélioration à partir des corrections reçues"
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
                in 12..19 -> "context"
                20 -> "reasoning"
                in 21..32 -> "reasoning"
                in 33..42 -> "response"
                in 43..47 -> "reasoning"
                else -> "adaptation"
            }
            add(OrionFoundationCapability(
                id = "intelligence.2_1.%02d".format(number),
                phase = 1, number = number, name = name, module = module
            ))
        }
        phaseTwoNames.forEachIndexed { index, name ->
            add(OrionFoundationCapability(
                id = "phase2.%02d".format(index + 1),
                phase = 2, number = index + 1, name = name, module = "core_intelligence"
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
