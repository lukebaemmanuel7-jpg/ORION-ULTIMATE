package com.orion.assistant.ui.interfaces

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orion.assistant.core.OrionAgentPersona
import com.orion.assistant.core.OrionAgentPersonaCatalog
import com.orion.assistant.ui.design.*

/**
 * Catalogue des profils d'agents ORION.
 * Les personas sont des métadonnées descriptives, pas des agents exécutables.
 */
object OrionAgentsInterface {
    private val agentIcons = mapOf(
        "orion" to "◉", "athena" to "⌘", "hephaestus" to "⚒",
        "argus" to "⛨", "hygieia" to "✓", "horus" to "◉",
        "ptah" to "⚙", "thoth" to "∑", "seshat" to "⌕",
        "mnemosyne" to "▤", "sophia" to "◇", "apollo" to "◎",
        "hermes" to "✉", "iris" to "◈", "maat" to "⚖",
        "isis" to "✧", "bes" to "◌", "kronos" to "◷",
        "demeter" to "⌁", "talos" to "⌘", "harmonia" to "≋"
    )

    fun build(context: Context): View {
        val scroll = ScrollView(context).apply {
            setBackgroundColor(OrionColors.Void)
            isFillViewport = true
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20f), context.dp(16f), context.dp(20f), context.dp(24f))
        }
        root.addView(orionText(context, "AGENTS", OrionTypography.H1, OrionColors.Text))

        val personas = runCatching { OrionAgentPersonaCatalog.all() }.getOrNull()
        if (personas == null) {
            root.addView(OrionComponents.cardInfo(context, "Catalogue indisponible",
                "La lecture du catalogue central des personas a échoué."))
            scroll.addView(root)
            return scroll
        }
        if (personas.isEmpty()) {
            root.addView(OrionComponents.cardInfo(context, "Catalogue vide",
                "Aucun profil n'est défini dans OrionAgentPersonaCatalog."))
            scroll.addView(root)
            return scroll
        }

        val masters = personas.filter { it.isMaster }
        val specialists = personas.filterNot { it.isMaster }
        root.addView(OrionComponents.cardInfo(context, "Équipe de référence",
            "${personas.size} profils · ${masters.size} orchestration centrale · ${specialists.size} spécialistes décrits"))

        if (masters.isNotEmpty()) {
            root.addView(OrionComponents.sectionTitle(context, "ORCHESTRATION CENTRALE"))
            masters.forEach { root.addView(buildAgentCard(context, it)) }
        }
        if (specialists.isNotEmpty()) {
            root.addView(OrionComponents.sectionTitle(context, "SPÉCIALISTES"))
            specialists.forEach { root.addView(buildAgentCard(context, it)) }
        }
        root.addView(OrionComponents.cardInfo(context, "STATUT D'EXÉCUTION NON EXPOSÉ",
            "Ce catalogue décrit les rôles, missions et styles. Il ne prouve pas qu'un adaptateur logiciel est enregistré ou qu'un agent est actuellement exécutable."))
        scroll.addView(root)
        return scroll
    }

    private fun buildAgentCard(context: Context, persona: OrionAgentPersona): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(14f), context.dp(12f), context.dp(14f), context.dp(12f))
            background = OrionDrawables.card(radius = OrionSpacing.Radius.MD)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = context.dp(8f)
            }
        }
        row.addView(TextView(context).apply {
            text = agentIcons[persona.id] ?: "◇"
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(OrionColors.AccentBright)
            layoutParams = LinearLayout.LayoutParams(context.dp(44f), context.dp(44f))
            background = OrionDrawables.circle(
                fill = OrionColors.Panel,
                stroke = if (persona.isMaster) OrionColors.AccentBright else OrionColors.Border
            )
        })
        val labels = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(12f), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        labels.addView(orionText(context, persona.displayName, OrionTypography.Body,
            if (persona.isMaster) OrionColors.AccentBright else OrionColors.Text))
        labels.addView(orionText(context, persona.domain, OrionTypography.Caption, OrionColors.Cyan).apply {
            setPadding(0, context.dp(3f), 0, 0)
        })
        labels.addView(orionText(context, persona.mission, OrionTypography.Caption, OrionColors.TextMuted).apply {
            setPadding(0, context.dp(5f), 0, 0)
        })
        row.addView(labels)
        return row
    }
}
