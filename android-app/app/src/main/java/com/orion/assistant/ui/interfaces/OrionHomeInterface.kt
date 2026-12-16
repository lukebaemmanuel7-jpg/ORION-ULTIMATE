package com.orion.assistant.ui.interfaces

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orion.assistant.ui.design.OrionColors
import com.orion.assistant.ui.design.OrionComponents
import com.orion.assistant.ui.design.OrionServiceLocator
import com.orion.assistant.ui.design.OrionDrawables
import com.orion.assistant.ui.design.OrionSpacing
import com.orion.assistant.ui.design.OrionTypography
import com.orion.assistant.ui.design.dp
import com.orion.assistant.ui.design.orionRow
import com.orion.assistant.ui.design.orionText

/**
 * Interface 1 — Accueil : noyau visuel, mesures système disponibles et accès rapides.
 * Les actions de navigation sont déléguées au conteneur ; aucun service n'est créé ici.
 */
object OrionHomeInterface {
    fun build(
        context: Context,
        onNavigate: (String) -> Unit = {}
    ): View {
        val scroll = ScrollView(context).apply {
            setBackgroundColor(OrionColors.Void)
            isFillViewport = true
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                context.dp(OrionSpacing.S5),
                context.dp(OrionSpacing.S4),
                context.dp(OrionSpacing.S5),
                context.dp(OrionSpacing.S4)
            )
        }

        // Noyau visuel : son animation ne prétend pas indiquer l'état de connexion.
        val orbWrapper = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, context.dp(280f))
            addView(
                OrionComponents.orb(context),
                LinearLayout.LayoutParams(context.dp(280f), context.dp(280f))
            )
        }
        root.addView(orbWrapper)

        root.addView(
            orionText(context, "ORION", OrionTypography.H1, OrionColors.Text).apply {
                gravity = Gravity.CENTER
                setPadding(0, context.dp(OrionSpacing.S4), 0, context.dp(OrionSpacing.S1))
            }
        )
        root.addView(
            orionText(
                context,
                "Comprendre · Anticiper · Analyser · Agir",
                OrionTypography.Caption,
                OrionColors.TextMuted
            ).apply {
                gravity = Gravity.CENTER
            }
        )

        // Snapshot réel ; si le probe ou une mesure manque, afficher une indisponibilité.
        val services = OrionServiceLocator.snapshot()
        val snapshot = services?.runtimeProbe?.snapshot()
        val totalRam = snapshot?.totalRamBytes ?: 0L
        val usedRamPercent = if (snapshot != null && totalRam > 0L) {
            (((totalRam - snapshot.availableRamBytes).coerceAtLeast(0L) * 100L) / totalRam)
                .coerceIn(0L, 100L).toString() + "%"
        } else {
            "—"
        }

        val grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(OrionSpacing.S6), 0, 0)
        }

        val row1 = orionRow(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            addView(
                OrionComponents.statCard(
                    context,
                    snapshot?.cpuCores?.takeIf { it > 0 }?.toString() ?: "—",
                    "Cœurs CPU"
                ),
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginEnd = context.dp(OrionSpacing.S3)
                }
            )
            addView(
                OrionComponents.statCard(context, usedRamPercent, "RAM utilisée"),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
        }
        grid.addView(row1)

        val row2 = orionRow(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = context.dp(OrionSpacing.S3)
            }
            addView(
                OrionComponents.statCard(
                    context,
                    snapshot?.batteryPercent?.let { "$it%" } ?: "—",
                    "Batterie"
                ),
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginEnd = context.dp(OrionSpacing.S3)
                }
            )
            addView(
                OrionComponents.statCard(
                    context,
                    if (services != null) "Présent" else "—",
                    "CORE",
                    if (services != null) OrionColors.Success else OrionColors.Muted
                ),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
        }
        grid.addView(row2)
        root.addView(grid)

        // Accès rapides délégués au conteneur de navigation.
        val actions = orionRow(context, gravity = Gravity.CENTER).apply {
            setPadding(0, context.dp(OrionSpacing.S6), 0, 0)
        }
        val quickActions = listOf(
            Triple("💬", "Messages", "messages"),
            Triple("✧", "Atelier", "workbench"),
            Triple("◉", "Réunion", "meeting"),
            Triple("♫", "Voix", "voice")
        )
        quickActions.forEach { (icon, label, destination) ->
            actions.addView(
                OrionComponents.iconButton(context, icon, label) {
                    onNavigate(destination)
                },
                LinearLayout.LayoutParams(
                    context.dp(OrionSpacing.IconButton),
                    context.dp(OrionSpacing.IconButton)
                ).apply {
                    marginStart = context.dp(OrionSpacing.S2)
                    marginEnd = context.dp(OrionSpacing.S2)
                }
            )
        }
        root.addView(actions)

        // Explicit preview entry: this shell is local and intentionally has no JS-to-CORE bridge.
        root.addView(TextView(context).apply {
            text = "APERÇU WEB  ·  NON CONNECTÉ AU CORE"
            textSize = 11f
            letterSpacing = 0.04f
            gravity = Gravity.CENTER
            setTextColor(OrionColors.Cyan)
            setPadding(
                context.dp(OrionSpacing.S4),
                context.dp(OrionSpacing.S4),
                context.dp(OrionSpacing.S4),
                context.dp(OrionSpacing.S4)
            )
            isFocusable = true
            isClickable = true
            background = OrionDrawables.card(
                fill = OrionColors.Panel,
                stroke = OrionColors.Border,
                radius = OrionSpacing.Radius.MD
            )
            setOnClickListener { onNavigate("web") }
        }, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = context.dp(OrionSpacing.S3)
        })

        root.addView(
            OrionComponents.cardInfo(
                context,
                "VOIX À LA DEMANDE",
                "Le microphone démarre uniquement après votre action explicite dans l'écran vocal. Aucun service d'écoute permanente ni Wake Word n'est actuellement activé."
            ).apply {
                setPadding(0, context.dp(OrionSpacing.S3), 0, 0)
            }
        )

        scroll.addView(root)
        return scroll
    }
}
