package com.orion.assistant.ui.interfaces

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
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
 * Interface 4 — Paramètres.
 * Values come from ORION's encrypted preferences and registered services.
 * Controls are only interactive when their setting is actually persisted here.
 */
object OrionSettingsInterface {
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
        root.addView(orionText(context, "PARAMÈTRES", OrionTypography.H1, OrionColors.Text))

        val services = OrionServiceLocator.snapshot()
        if (services == null) {
            root.addView(statusCard(context, "SERVICES NON DISPONIBLES",
                "Les paramètres chiffrés et l'état des services ne sont pas accessibles tant que le CORE hôte n'est pas initialisé.",
                OrionColors.Warning))
            scroll.addView(root)
            return scroll
        }

        root.addView(OrionComponents.sectionTitle(context, "INTERFACE"))
        root.addView(statusCard(context, "CHARTE ORION",
            "Thème officiel actif : noir profond, bleu électrique et cyan. Cette interface conserve la charte commune Android / Web / PWA.",
            OrionColors.Cyan))

        root.addView(OrionComponents.sectionTitle(context, "INTELLIGENCE ARTIFICIELLE"))
        val modelDescription = runCatching {
            "Profil matériel : " + (services.runtimeProbe.snapshot()?.let {
                "${it.totalRamBytes / (1024L * 1024L)} Mo RAM · ${it.cpuCores} cœurs CPU"
            } ?: "indisponible")
        }.getOrDefault("Profil matériel indisponible")
        root.addView(statusCard(context, "MODÈLE GGUF NATIF",
            "La gestion et l'importation des modèles sont disponibles dans le gestionnaire GGUF natif de l'application. $modelDescription",
            OrionColors.Cyan))
        val termuxPaired = !services.securePrefs.getString("termux_bridge_token", null).isNullOrBlank()
        root.addView(statusCard(context, "TERMUX / QWEN",
            if (termuxPaired) "Jeton de liaison enregistré dans les préférences chiffrées. Cela ne garantit pas que le runtime soit actuellement joignable."
            else "Aucun jeton de liaison Termux enregistré. Le runtime n'est pas déclaré connecté.",
            if (termuxPaired) OrionColors.Success else OrionColors.Muted))
        root.addView(statusCard(context, "ROUTAGE LOCAL",
            "Le choix du fournisseur et la disponibilité du modèle sont déterminés par le routeur existant. Aucun réglage local prioritaire non connecté n'est exposé ici.",
            OrionColors.Muted))

        root.addView(OrionComponents.sectionTitle(context, "MÉMOIRE & CONFIDENTIALITÉ"))
        val memoryEnabled = runCatching {
            services.securePrefs.getBoolean("personal_memory_enabled", false)
        }.getOrDefault(false)
        addSwitch(
            context, root, "Mémoire personnelle",
            "Autoriser le coordinateur de mémoire à utiliser les souvenirs personnels.",
            memoryEnabled
        ) { enabled ->
            runCatching {
                services.securePrefs.putBoolean("personal_memory_enabled", enabled)
                services.securePrefs.getBoolean("personal_memory_enabled", !enabled) == enabled
            }.getOrDefault(false)
        }
        root.addView(statusCard(context, "HISTORIQUE CHIFFRÉ",
            "L'historique conversationnel est conservé par le dépôt local chiffré. La présente interface ne modifie ni ne désactive ce stockage.",
            OrionColors.Success))
        root.addView(statusCard(context, "SAUVEGARDE CHIFFRÉE",
            "L'exportation et l'importation des sauvegardes restent accessibles depuis les commandes de sauvegarde de l'application principale.",
            OrionColors.Muted))

        root.addView(OrionComponents.sectionTitle(context, "FÉDÉRATION"))
        val identity = runCatching { services.identityService.existingIdentity() }.getOrNull()
        root.addView(statusCard(context, "IDENTITÉ LOCALE",
            if (identity == null) "Aucune identité fédérée locale provisionnée."
            else "Identité cryptographique locale provisionnée. Les détails sensibles ne sont pas affichés dans ce panneau.",
            if (identity == null) OrionColors.Muted else OrionColors.Success))
        root.addView(statusCard(context, "PAIRS & CONFIANCE",
            "La gestion de l'appairage, des pairs et de la révocation est disponible dans l'espace Fédération de l'application principale.",
            OrionColors.Cyan))

        scroll.addView(root)
        return scroll
    }

    private fun addSwitch(
        context: Context,
        parent: LinearLayout,
        title: String,
        subtitle: String,
        initialValue: Boolean,
        persist: (Boolean) -> Boolean
    ) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3))
            background = OrionDrawables.card(fill = OrionColors.Panel, stroke = OrionColors.Border, radius = Radius.MD)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = context.dp(OrionSpacing.S2)
            }
        }
        val labels = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        labels.addView(orionText(context, title, OrionTypography.Body, OrionColors.Text))
        labels.addView(orionText(context, subtitle, OrionTypography.Caption, OrionColors.TextMuted).apply {
            setPadding(0, context.dp(OrionSpacing.S1), 0, 0)
        })
        val toggle = Switch(context).apply {
            isChecked = initialValue
            minWidth = context.dp(OrionSpacing.TouchMin)
            setOnCheckedChangeListener { button, checked ->
                val saved = persist(checked)
                if (!saved) {
                    button.setOnCheckedChangeListener(null)
                    button.isChecked = !checked
                    button.setOnCheckedChangeListener { view, value ->
                        if (!persist(value)) view.isChecked = !value
                    }
                }
            }
        }
        row.addView(labels)
        row.addView(toggle)
        parent.addView(row)
    }

    private fun statusCard(context: Context, title: String, description: String, accent: Int): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3))
            background = OrionDrawables.card(fill = OrionColors.Panel, stroke = accent, radius = Radius.MD)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = context.dp(OrionSpacing.S2)
            }
            addView(orionText(context, title, OrionTypography.Overline, accent))
            addView(orionText(context, description, OrionTypography.BodySmall, OrionColors.TextDim).apply {
                setPadding(0, context.dp(OrionSpacing.S2), 0, 0)
            })
        }
}
