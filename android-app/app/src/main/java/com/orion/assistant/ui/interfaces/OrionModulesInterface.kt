package com.orion.assistant.ui.interfaces

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.orion.assistant.core.OrionAgentPersonaCatalog
import com.orion.assistant.ui.design.OrionColors
import com.orion.assistant.ui.design.OrionComponents
import com.orion.assistant.ui.design.OrionServiceLocator
import com.orion.assistant.ui.design.OrionSpacing
import com.orion.assistant.ui.design.dp
import com.orion.assistant.ui.design.orionText
import com.orion.assistant.ui.design.OrionTypography

/** Modules screen backed by the single CORE registry; personas remain descriptive metadata. */
object OrionModulesInterface {
    fun build(context: Context): View {
        val scroll = ScrollView(context).apply {
            setBackgroundColor(OrionColors.Void)
            isFillViewport = true
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S4),
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S6))
        }
        root.addView(orionText(context, "MODULES", OrionTypography.H1, OrionColors.Text))

        val services = OrionServiceLocator.snapshot()
        if (services == null) {
            root.addView(OrionComponents.sectionTitle(context, "ÉTAT DU CORE"))
            root.addView(OrionComponents.cardInfo(
                context, "CORE INDISPONIBLE",
                "Le registre central des capacités n'est pas accessible. Aucun module n'est déclaré opérationnel."
            ))
            root.addView(agentCatalogueCard(context))
            scroll.addView(root)
            return scroll
        }

        val capabilitiesResult = runCatching { services.capabilityRegistry.available() }
        val capabilities = capabilitiesResult.getOrNull().orEmpty()
        root.addView(OrionComponents.sectionTitle(context, "CAPACITÉS ENREGISTRÉES"))
        root.addView(OrionComponents.cardInfo(
            context,
            if (capabilitiesResult.isSuccess) "${capabilities.size} CAPACITÉ(S) DANS LE REGISTRE CORE" else "REGISTRE INDISPONIBLE",
            if (capabilitiesResult.isSuccess) {
                "La liste provient du registre central. Un enregistrement ne garantit pas à lui seul que les autorisations sont accordées ou que chaque exécution réussira."
            } else {
                "La lecture du registre a échoué. L'état des capacités ne peut pas être confirmé."
            }
        ))

        if (capabilitiesResult.isFailure) {
            root.addView(OrionComponents.cardInfo(
                context, "ÉTAT NON VÉRIFIÉ",
                "ORION ne peut pas déterminer quelles capacités sont enregistrées."
            ))
        } else if (capabilities.isEmpty()) {
            root.addView(OrionComponents.cardInfo(
                context, "AUCUNE CAPACITÉ ENREGISTRÉE",
                "Le registre ne retourne actuellement aucune capacité disponible."
            ))
        } else {
            capabilities.sortedBy { it.title.lowercase() }.forEach { capability ->
                val permissions = capability.requiredPermissions
                    .map { it.name }.sorted()
                    .ifEmpty { listOf("AUCUNE PERMISSION SPÉCIALE DÉCLARÉE") }
                    .joinToString(" · ")
                val risk = if (capability.destructive) {
                    "ACTION SENSIBLE · confirmation ponctuelle requise"
                } else {
                    "Action non déclarée destructive"
                }
                root.addView(OrionComponents.cardInfo(
                    context,
                    capability.title,
                    "ID : ${capability.id}\nAutorisations : $permissions\n$risk"
                ))
            }
        }

        root.addView(OrionComponents.sectionTitle(context, "SERVICES ORION"))
        root.addView(serviceCard(
            context, "TÂCHES PERSONNELLES",
            "Gestionnaire de tâches fourni par les services CORE.",
            true
        ))
        val identityExists = runCatching {
            services.identityService.existingIdentity() != null
        }.getOrDefault(false)
        root.addView(serviceCard(
            context, "IDENTITÉ FÉDÉRÉE",
            if (identityExists) "Identité locale existante détectée." else "Aucune identité fédérée locale détectée.",
            identityExists
        ))

        // Vault en lecture seule : expose les index des dépôts chiffrés existants.
        // Aucun export, effacement ou accès aux clés n'est déclenché depuis cet écran.
        root.addView(OrionComponents.sectionTitle(context, "VAULT — STOCKAGE CHIFFRÉ"))
        val vaultKnowledge = runCatching { services.dataRepository.listKnowledge(limit = 100000).size }
        val vaultConversations = runCatching { services.dataRepository.listConversationIds().size }
        root.addView(OrionComponents.cardInfo(
            context,
            if (vaultKnowledge.isSuccess && vaultConversations.isSuccess) "DÉPÔTS LOCAUX ACCESSIBLES"
            else "ÉTAT DU VAULT PARTIELLEMENT INDISPONIBLE",
            "Connaissances chiffrées : ${vaultKnowledge.getOrNull()?.toString() ?: "—"}\n" +
                "Conversations indexées : ${vaultConversations.getOrNull()?.toString() ?: "—"}\n" +
                "Protection : dépôt applicatif chiffré existant. Les clés ne sont ni affichées ni exportées ici."
        ))

        val knownVaultSettings = listOf(
            "personal_memory_enabled" to "Mémoire personnelle",
            "termux_bridge_token" to "Jeton de liaison Termux",
            "orion_sync_endpoint" to "Endpoint de synchronisation"
        )
        knownVaultSettings.forEach { (key, label) ->
            val value = runCatching { services.securePrefs.getString(key, null) }.getOrNull()
            val shown = when {
                value == null -> "Non défini"
                key == "termux_bridge_token" -> "Présent · valeur masquée"
                key == "personal_memory_enabled" -> if (value == "@orion:boolean:true") "Activée" else "Désactivée"
                else -> value
            }
            root.addView(OrionComponents.cardInfo(context, label, shown))
        }
        root.addView(OrionComponents.cardInfo(
            context, "INVENTAIRE LIMITÉ",
            "Seules les préférences connues explicitement dans le code sont présentées. Le magasin chiffré ne fournit pas d'API d'énumération des clés ; aucune clé inconnue n'est devinée."
        ))

        root.addView(OrionComponents.sectionTitle(context, "AGENTS SPÉCIALISÉS"))
        root.addView(agentCatalogueCard(context))

        scroll.addView(root)
        return scroll
    }

    private fun agentCatalogueCard(context: Context): View {
        val personas = OrionAgentPersonaCatalog.all()
        return OrionComponents.cardInfo(
            context,
            "CATALOGUE : ${personas.size} PROFILS D'AGENTS",
            personas.joinToString("\n") { persona ->
                val label = if (persona.isMaster) "ORCHESTRATION CENTRALE" else persona.domain
                "• ${persona.displayName} — $label"
            } + "\n\nCes profils décrivent les rôles et responsabilités. Le statut des fournisseurs exécutables n'est pas exposé par le ServiceLocator : aucun nombre d'agents actifs n'est annoncé."
        )
    }

    private fun serviceCard(
        context: Context,
        title: String,
        description: String,
        available: Boolean
    ): View = OrionComponents.cardInfo(
        context,
        "${if (available) "●" else "○"} $title",
        "${if (available) "Service présent" else "État non disponible"} · $description"
    )
}
