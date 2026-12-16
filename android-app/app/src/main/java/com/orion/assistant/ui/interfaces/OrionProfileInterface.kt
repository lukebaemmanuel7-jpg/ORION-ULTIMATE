package com.orion.assistant.ui.interfaces

import android.content.Context
import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Button
import android.widget.Toast
import com.orion.assistant.ui.design.OrionColors
import com.orion.assistant.ui.design.OrionComponents
import com.orion.assistant.ui.design.OrionDrawables
import com.orion.assistant.ui.design.OrionServiceLocator
import com.orion.assistant.ui.design.OrionSpacing
import com.orion.assistant.ui.design.OrionSpacing.Radius
import com.orion.assistant.ui.design.OrionTypography
import com.orion.assistant.ui.design.dp
import com.orion.assistant.ui.design.orionRow
import com.orion.assistant.ui.design.orionText

/** Interface 5 — Profil. Displays only data exposed by ORION's existing services. */
object OrionProfileInterface {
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
        root.addView(orionText(context, "PROFIL", OrionTypography.H1, OrionColors.Text))

        val services = OrionServiceLocator.snapshot()
        if (services == null) {
            root.addView(statusCard(context, "CORE INDISPONIBLE",
                "Le profil ne peut pas charger les données personnelles tant que les services ORION ne sont pas initialisés.",
                OrionColors.Warning))
            scroll.addView(root)
            return scroll
        }

        val identity = runCatching { services.identityService.existingIdentity() }.getOrNull()
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S5),
                context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S5))
            background = OrionDrawables.card(fill = OrionColors.Panel, stroke = OrionColors.BorderStrong, radius = Radius.LG)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = context.dp(OrionSpacing.S4)
            }
        }
        header.addView(TextView(context).apply {
            text = "👤"
            textSize = 32f
            gravity = Gravity.CENTER
            setTextColor(OrionColors.AccentBright)
            layoutParams = LinearLayout.LayoutParams(context.dp(OrionSpacing.IconButton), context.dp(OrionSpacing.IconButton))
            background = OrionDrawables.circle(fill = OrionColors.PanelDeep, stroke = OrionColors.Accent)
        })
        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(OrionSpacing.S4), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        info.addView(orionText(context, "UTILISATEUR ORION", OrionTypography.H3, OrionColors.Text))
        info.addView(orionText(
            context,
            if (identity != null) "Identité fédérée provisionnée · protocole v${identity.protocolVersion}"
            else "Profil local · identité fédérée non provisionnée",
            OrionTypography.Caption,
            OrionColors.Cyan
        ).apply { setPadding(0, context.dp(OrionSpacing.S1), 0, 0) })
        header.addView(info)
        root.addView(header)

        root.addView(OrionComponents.sectionTitle(context, "STATISTIQUES"))
        val stats = OrionStatsProvider.snapshot()
        val taskStats = runCatching { services.taskManager.stats() }.getOrNull()
        val messagesCount = services.conversationHistory.size
        val knowledgeCount = stats.knowledgeCount
        val runtime = runCatching { services.runtimeProbe.snapshot() }.getOrNull()
        val activePeerCount = stats.activePeers
        val row1 = orionRow(context)
        row1.addView(
            OrionComponents.statCard(context, messagesCount.toString(), "Messages"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(OrionSpacing.S3) }
        )
        row1.addView(
            OrionComponents.statCard(context, taskStats?.total?.toString() ?: "—", "Tâches"),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        root.addView(row1)

        val row2 = orionRow(context).apply { setPadding(0, context.dp(OrionSpacing.S3), 0, 0) }
        row2.addView(
            OrionComponents.statCard(context, knowledgeCount?.toString() ?: "—", "Connaissances"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(OrionSpacing.S3) }
        )
        row2.addView(
            OrionComponents.statCard(context, OrionStatsProvider.format(stats.conversationCount), "Conversations"),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        root.addView(row2)
        val row3 = orionRow(context).apply { setPadding(0, context.dp(OrionSpacing.S3), 0, 0) }
        row3.addView(
            OrionComponents.statCard(context, OrionStatsProvider.format(stats.memoryCount), "Faits mémoire"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(OrionSpacing.S3) }
        )
        row3.addView(
            OrionComponents.statCard(context, activePeerCount?.toString() ?: "—", "Pairs actifs"),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        root.addView(row3)
        root.addView(statusCard(context, "ÉTAT DE L'APPAREIL",
            runtime?.let {
                "RAM disponible : " + (it.availableRamBytes / (1024L * 1024L)) +
                    " MiB · Stockage disponible : " + (it.availableStorageBytes / (1024L * 1024L)) +
                    " MiB · CPU : " + it.cpuCores + " cœurs · Batterie : " +
                    (stats.batteryPercent?.let { value -> "$value %" } ?: "—") + " · Réseau : " +
                    if (it.networkAvailable) "disponible" else "indisponible"
            } ?: "Mesures système indisponibles.",
            OrionColors.Cyan))
        root.addView(statusCard(context, "PRÉCISION DES INDICATEURS",
            "Les messages correspondent à l'historique de la conversation active. Les connaissances et faits mémoire sont comptés depuis les dépôts locaux. Les pairs actifs sont ceux dont l'autorisation n'a pas expiré. La durée de session n'est pas exposée par le CORE.",
            OrionColors.Muted))

        root.addView(OrionComponents.sectionTitle(context, "IDENTITÉ FÉDÉRÉE"))
        if (identity != null) {
            addRow(context, root, "ID local", identity.deviceId)
            addRow(context, root, "Protocole", "v${identity.protocolVersion}")
            addRow(context, root, "Clé de signature", "SHA-256 · ${identity.signingKeyId.take(16)}…")
            addRow(context, root, "Clé protégée matériellement",
                when (stats.signingHardwareBacked) {
                    true -> "Oui"
                    false -> "Non"
                    null -> "Non vérifié"
                })
        } else {
            root.addView(OrionComponents.cardInfo(
                context,
                "AUCUNE IDENTITÉ FÉDÉRÉE",
                "Aucune identité cryptographique locale existante. Cette page ne crée pas de clés et ne lance aucun appairage."
            ))
        }


        root.addView(OrionComponents.sectionTitle(context, "PAIRS FÉDÉRÉS"))
        val trustedPeers = runCatching {
            services.identityService.peerTrustStore().listTrustedPeers()
        }.getOrNull()
        if (trustedPeers == null) {
            root.addView(statusCard(context, "REGISTRE INDISPONIBLE",
                "Le registre chiffré des pairs n'a pas pu être lu.", OrionColors.Warning))
        } else {
            val nowSeconds = System.currentTimeMillis() / 1000L
            val activePeers = trustedPeers.filter { it.expiresAtEpochSeconds > nowSeconds }
            if (trustedPeers.isEmpty()) {
                root.addView(statusCard(context, "AUCUN PAIR",
                    "Aucun appareil n'est enregistré dans le registre de confiance.", OrionColors.Muted))
            }
            trustedPeers.forEach { record ->
                val peer = record.device
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3),
                        context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3))
                    background = OrionDrawables.card(fill = OrionColors.Panel, stroke = OrionColors.Border, radius = Radius.MD)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                        bottomMargin = context.dp(OrionSpacing.S2)
                    }
                }
                card.addView(orionText(context, peer.displayName.ifBlank { peer.deviceId },
                    OrionTypography.H3, OrionColors.Text))
                card.addView(orionText(context, peer.deviceId,
                    OrionTypography.Caption, OrionColors.TextMuted))
                val isActive = record.expiresAtEpochSeconds > nowSeconds
                card.addView(orionText(context,
                    if (isActive) "AUTORISATION ACTIVE" else "AUTORISATION EXPIRÉE / RÉVOQUÉE",
                    OrionTypography.Overline,
                    if (isActive) OrionColors.Success else OrionColors.Muted))
                if (isActive) card.addView(Button(context).apply {
                    text = "Révoquer l'accès"
                    setOnClickListener {
                        AlertDialog.Builder(context)
                            .setTitle("Révoquer ce pair ?")
                            .setMessage("L'accès de " + peer.deviceId + " sera révoqué localement. Les autorisations seront supprimées et une révocation permanente sera enregistrée. Cette action ne peut pas être annulée.")
                            .setNegativeButton("Annuler", null)
                            .setPositiveButton("Confirmer la révocation") { _, _ ->
                                val result = runCatching {
                                    services.identityService.revokePeer(peer.deviceId, explicitlyApproved = true)
                                }.getOrNull()
                                val message = when (result?.name) {
                                    "APPLIED" -> "Pair révoqué."
                                    "ALREADY_APPLIED" -> "Pair déjà révoqué."
                                    "STORAGE_FAILURE" -> "Révocation enregistrée, nettoyage à reprendre."
                                    else -> "Révocation refusée ou impossible."
                                }
                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                (context as? OrionInterfacesActivity)?.reloadCurrentScreen()
                            }
                            .show()
                    }
                })
                root.addView(card)
            }
        }

        root.addView(OrionComponents.sectionTitle(context, "ACTIVITÉ"))
        root.addView(statusCard(context, "TÂCHES PERSONNELLES",
            taskStats?.let {
                "Total : ${it.total} · En attente : ${it.pending} · En cours : ${it.inProgress} · Terminées : ${it.completed} · En retard : ${it.overdue}"
            } ?: "Statistiques des tâches indisponibles.",
            OrionColors.Cyan))
        root.addView(statusCard(context, "MISSIONS DES AGENTS",
            "Les missions des agents sont distinctes des tâches personnelles. Leur compteur n'est pas exposé par les services de profil actuels.",
            OrionColors.Muted))

        scroll.addView(root)
        return scroll
    }

    private fun addRow(context: Context, parent: LinearLayout, title: String, value: String) {
        parent.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3))
            background = OrionDrawables.card(fill = OrionColors.Panel, stroke = OrionColors.Border, radius = Radius.MD)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = context.dp(OrionSpacing.S2)
            }
            addView(orionText(context, title, OrionTypography.BodySmall, OrionColors.Text).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(orionText(context, value, OrionTypography.Caption, OrionColors.TextMuted).apply {
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = Gravity.END
            })
        })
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
