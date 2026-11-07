package com.orion.assistant

/**
 * Catalogue central des capacités ORION.
 *
 * Ce registre décrit l'état fonctionnel affichable par l'interface. Il ne
 * déclenche aucune permission ni aucune action Android à lui seul.
 */
enum class OrionModuleState {
    DISABLED,
    READY,
    RUNNING,
    NEEDS_PERMISSION,
    NEEDS_CONFIGURATION,
    ERROR
}

enum class OrionModuleGroup {
    INTELLIGENCE,
    INTERACTION,
    KNOWLEDGE,
    AUTOMATION,
    SYSTEM,
    PRIVACY
}

data class OrionModule(
    val id: String,
    val title: String,
    val subtitle: String,
    val group: OrionModuleGroup,
    val state: OrionModuleState,
    val requiresExplicitUserAction: Boolean = true
)

object OrionModuleRegistry {
    val modules: List<OrionModule> = listOf(
        OrionModule("assistant", "Assistant IA", "Conversation et orchestration", OrionModuleGroup.INTELLIGENCE, OrionModuleState.READY),
        OrionModule("local_model", "Moteur GGUF", "Intelligence locale sur l'appareil", OrionModuleGroup.INTELLIGENCE, OrionModuleState.NEEDS_CONFIGURATION),
        OrionModule("memory", "Mémoire personnelle", "Informations conservées sous contrôle", OrionModuleGroup.INTELLIGENCE, OrionModuleState.READY),
        OrionModule("voice", "Voix", "Dictée et lecture vocale à la demande", OrionModuleGroup.INTERACTION, OrionModuleState.NEEDS_PERMISSION),
        OrionModule("knowledge", "Centre de connaissances", "Documents locaux et recherche facultative", OrionModuleGroup.KNOWLEDGE, OrionModuleState.NEEDS_CONFIGURATION),
        OrionModule("android_actions", "Actions Android", "Ouverture contrôlée des fonctions système", OrionModuleGroup.SYSTEM, OrionModuleState.READY),
        OrionModule("routines", "Automatisations", "Routines planifiées et validées", OrionModuleGroup.AUTOMATION, OrionModuleState.NEEDS_CONFIGURATION),
        OrionModule("tasks", "Gestionnaire de tâches", "Liste locale, priorités et suivi", OrionModuleGroup.AUTOMATION, OrionModuleState.READY),
        OrionModule("missions", "Planificateur de missions", "Découpage local en étapes à valider", OrionModuleGroup.AUTOMATION, OrionModuleState.READY),
        OrionModule("appearance", "Personnalisation", "Thèmes et préférences d'affichage", OrionModuleGroup.SYSTEM, OrionModuleState.READY),
        OrionModule("privacy", "Confidentialité & sécurité", "Permissions, données et réseau", OrionModuleGroup.PRIVACY, OrionModuleState.READY),
        OrionModule("diagnostics", "Diagnostic", "État réel du moteur et rapports", OrionModuleGroup.SYSTEM, OrionModuleState.READY)
    )

    fun find(id: String): OrionModule? = modules.firstOrNull { it.id == id }

    fun inGroup(group: OrionModuleGroup): List<OrionModule> =
        modules.filter { it.group == group }
}
