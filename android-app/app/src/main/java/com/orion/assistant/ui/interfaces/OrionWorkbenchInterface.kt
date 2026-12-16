package com.orion.assistant.ui.interfaces

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orion.assistant.ui.design.OrionColors
import com.orion.assistant.ui.design.OrionComponents
import com.orion.assistant.ui.design.OrionDrawables
import com.orion.assistant.ui.design.OrionServiceLocator
import com.orion.assistant.ui.design.OrionSpacing
import com.orion.assistant.ui.design.OrionSpacing.Radius
import com.orion.assistant.ui.design.OrionTypography
import com.orion.assistant.ui.design.dp
import com.orion.assistant.ui.design.orionText

/**
 * Interface 3 — Workbench / Atelier.
 * Reports installed CORE capabilities and routes requests through the existing
 * MainActivity conversation pipeline. It does not fabricate generated results.
 */
object OrionWorkbenchInterface {
    private data class ToolTab(val id: String, val label: String, val title: String, val description: String)

    private val toolTabs = listOf(
        ToolTab("image", "IMAGE", "IMAGE & VISUELS", "Création et analyse visuelles."),
        ToolTab("hologram", "HOLOGRAMME", "VISUALISATION 3D", "Préparation de visualisations et représentations spatiales."),
        ToolTab("code", "CODE", "ENVIRONNEMENT CODE", "Conception, lecture et explication de code."),
        ToolTab("sources", "SOURCES", "RECHERCHE & SOURCES", "Recherche documentaire et traçabilité des références.")
    )

    fun build(context: Context): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(OrionColors.Void)
        }
        root.addView(
            orionText(context, "ATELIER", OrionTypography.H1, OrionColors.Text).apply {
                setPadding(context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S4),
                    context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S2))
            }
        )

        val tabs = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(OrionColors.PanelDeep)
            setPadding(context.dp(OrionSpacing.S2), 0, context.dp(OrionSpacing.S2), 0)
        }
        val tabViews = mutableListOf<TextView>()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S5))
        }
        var activeTab = 0

        fun renderTab(index: Int) {
            activeTab = index
            tabViews.forEachIndexed { i, view ->
                val selected = i == activeTab
                view.setTextColor(if (selected) OrionColors.AccentBright else OrionColors.TextMuted)
                view.background = if (selected) OrionDrawables.card(
                    fill = OrionColors.Panel, stroke = OrionColors.BorderStrong, radius = Radius.MD
                ) else null
            }
            renderToolContent(context, content, toolTabs[index])
        }

        toolTabs.forEachIndexed { index, item ->
            val tab = TextView(context).apply {
                text = item.label
                OrionTypography.apply(this, OrionTypography.Overline)
                setPadding(context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S3),
                    context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S3))
                minHeight = context.dp(OrionSpacing.TouchMin)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setOnClickListener { renderTab(index) }
            }
            tabs.addView(tab, LinearLayout.LayoutParams(0, -2, 1f))
            tabViews += tab
        }
        root.addView(tabs)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            isFillViewport = true
        }
        scroll.addView(content)
        root.addView(scroll)

        root.addView(
            OrionComponents.inputGroup(
                context,
                hint = "Décrire le travail à effectuer dans l'Atelier…",
                sendLabel = "➤",
                onSend = { prompt ->
                    OrionServiceLocator.snapshot()?.sendMessage?.invoke(
                        "Depuis l'Atelier ORION (${toolTabs[activeTab].label}) : $prompt"
                    )
                }
            ).apply {
                setPadding(context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S2),
                    context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S4))
            }
        )

        renderTab(0)
        return root
    }

    private fun renderToolContent(context: Context, target: LinearLayout, tab: ToolTab) {
        target.removeAllViews()
        target.addView(OrionComponents.sectionTitle(context, tab.title))
        target.addView(
            OrionComponents.cardInfo(
                context, "ESPACE DE TRAVAIL",
                tab.description + " Les résultats apparaîtront ici uniquement lorsqu'un moteur réel sera connecté."
            ).apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = context.dp(OrionSpacing.S3)
                }
            }
        )

        val services = OrionServiceLocator.snapshot()
        if (services == null) {
            target.addView(statusCard(context, "CORE INDISPONIBLE",
                "Les services ORION ne sont pas enregistrés. Aucune capacité ne peut être annoncée comme active.",
                OrionColors.Warning))
            return
        }

        val installed = runCatching { services.capabilityRegistry.available() }.getOrDefault(emptyList())
        val matching = installed.filter { descriptor ->
            val searchable = (descriptor.id + " " + descriptor.title).lowercase()
            when (tab.id) {
                "image" -> listOf("image", "vision", "visual", "photo", "camera").any { searchable.contains(it) }
                "hologram" -> listOf("3d", "hologram", "spatial", "render", "visual").any(searchable::contains)
                "code" -> listOf("code", "git", "repository", "file", "terminal", "developer").any(searchable::contains)
                "sources" -> listOf("search", "web", "source", "research", "document").any(searchable::contains)
                else -> false
            }
        }

        if (matching.isEmpty()) {
            target.addView(statusCard(context, "CAPACITÉ NON CONNECTÉE",
                "Aucune capacité installée correspondant à cet espace n'a été trouvée dans le registre du CORE. L'Atelier peut transmettre une demande au CORE, mais ne prétend pas produire directement ce résultat.",
                OrionColors.Muted))
        } else {
            target.addView(OrionComponents.sectionTitle(context, "CAPACITÉS DU CORE"))
            matching.forEach { descriptor ->
                val permissions = descriptor.requiredPermissions.joinToString { it.name }
                    .ifBlank { "Aucune permission spéciale déclarée" }
                val destructive = if (descriptor.destructive)
                    "\nConfirmation requise pour les actions sensibles." else ""
                target.addView(
                    OrionComponents.cardInfo(
                        context, descriptor.title,
                        "ID : ${descriptor.id}\nAutorisations : $permissions$destructive"
                    ).apply {
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                            bottomMargin = context.dp(OrionSpacing.S2)
                        }
                    }
                )
            }
        }

        target.addView(OrionComponents.sectionTitle(context, "MODE D'UTILISATION"))
        target.addView(statusCard(context, "DEMANDE AU CORE",
            "Décrivez votre objectif dans le champ ci-dessous. ORION traitera la demande avec les capacités effectivement disponibles et signalera les limites rencontrées.",
            OrionColors.Cyan))
    }

    private fun statusCard(context: Context, title: String, description: String, accent: Int): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S4),
                context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S4))
            background = OrionDrawables.card(fill = OrionColors.Panel, stroke = accent, radius = Radius.MD)
            addView(orionText(context, title, OrionTypography.Overline, accent))
            addView(orionText(context, description, OrionTypography.Body, OrionColors.TextDim).apply {
                setPadding(0, context.dp(OrionSpacing.S2), 0, 0)
            })
        }
}
