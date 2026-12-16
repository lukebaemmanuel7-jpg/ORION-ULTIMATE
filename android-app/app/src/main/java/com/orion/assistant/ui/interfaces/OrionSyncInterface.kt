package com.orion.assistant.ui.interfaces

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.orion.assistant.ui.design.*

/**
 * Read-only view of the durable federated sync outbox.
 *
 * Delivery is intentionally not started here: the app does not currently expose
 * a configured peer TLS socket factory or a delivery worker through the shared
 * service locator. A localhost HTTP bridge URL is not a valid federated HTTPS peer.
 */
object OrionSyncInterface {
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
        root.addView(orionText(context, "SYNCHRONISATION", OrionTypography.H1, OrionColors.Text))

        val identity = OrionServiceLocator.snapshot()?.identityService
        if (identity == null) {
            root.addView(OrionComponents.cardInfo(context, "CORE INDISPONIBLE",
                "Le service fédéré n'est pas enregistré. L'outbox ne peut pas être consultée."))
            scroll.addView(root)
            return scroll
        }

        val entries = runCatching { identity.syncOutbox().snapshot() }.getOrNull()
        if (entries == null) {
            root.addView(OrionComponents.cardInfo(context, "OUTBOX INDISPONIBLE",
                "La lecture du journal de synchronisation a échoué."))
            scroll.addView(root)
            return scroll
        }

        val pending = entries.count {
            it.state == com.orion.assistant.core.OrionSyncJournalState.PENDING ||
                it.state == com.orion.assistant.core.OrionSyncJournalState.IN_FLIGHT
        }
        val inFlight = entries.count {
            it.state == com.orion.assistant.core.OrionSyncJournalState.IN_FLIGHT
        }
        val failed = entries.count {
            it.state == com.orion.assistant.core.OrionSyncJournalState.FAILED
        }
        root.addView(OrionComponents.sectionTitle(context, "JOURNAL DURABLE"))
        root.addView(OrionComponents.cardInfo(context, "LOTS EN ATTENTE",
            "$pending en attente · $inFlight en cours · $failed en échec · ${entries.size} au total"))

        if (entries.isEmpty()) {
            root.addView(OrionComponents.cardInfo(context, "OUTBOX VIDE",
                "Aucun lot fédéré n'est actuellement enregistré."))
        } else {
            entries.asReversed().take(30).forEach { entry ->
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3),
                        context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3))
                    background = OrionDrawables.card(radius = OrionSpacing.Radius.MD)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                        bottomMargin = context.dp(OrionSpacing.S2)
                    }
                }
                card.addView(orionText(context, "Lot ${entry.id.take(16)}…",
                    OrionTypography.Body, OrionColors.Text))
                card.addView(orionText(context,
                    "Pair : ${entry.peerDeviceId.take(16)}… · ${entry.state.name}",
                    OrionTypography.Caption, OrionColors.Cyan).apply {
                    setPadding(0, context.dp(OrionSpacing.S1), 0, 0)
                })
                card.addView(orionText(context,
                    "${entry.itemIds.size} élément(s) · ${entry.attempts} tentative(s)",
                    OrionTypography.Caption, OrionColors.TextMuted).apply {
                    setPadding(0, context.dp(OrionSpacing.S1), 0, 0)
                })
                root.addView(card)
            }
            if (entries.size > 30) {
                root.addView(OrionComponents.cardInfo(context, "LISTE LIMITÉE",
                    "30 lots récents affichés sur ${entries.size}."))
            }
        }

        root.addView(OrionComponents.sectionTitle(context, "PRÉREQUIS DE LIVRAISON"))
        val trustedPeers = runCatching { identity.peerTrustStore().listTrustedPeers() }.getOrNull()
        root.addView(OrionComponents.cardInfo(context, "PAIRS DE CONFIANCE",
            trustedPeers?.let { "${it.size} pair(s) enregistré(s). Chaque pair doit aussi disposer de l'autorisation sync:read pour le domaine concerné." }
                ?: "Inventaire des pairs indisponible."))
        val configuredEndpoint = runCatching {
            OrionServiceLocator.snapshot()?.securePrefs?.getString("orion_sync_endpoint", null)
        }.getOrNull()
        root.addView(OrionComponents.cardInfo(context, "ENDPOINT",
            if (configuredEndpoint.isNullOrBlank()) "Aucun endpoint configuré."
            else "Un endpoint local est enregistré. Cette valeur n'est pas automatiquement un endpoint fédéré HTTPS."))

        root.addView(OrionComponents.cardInfo(context, "LIVRAISON NON ACTIVÉE DEPUIS CET ÉCRAN",
            "Le coordinateur Android et le transport HTTPS existent, mais aucun transport TLS configuré ni worker de livraison n'est exposé à cette interface. Aucun lot ne sera marqué comme envoyé sans échange réel et ACK signé vérifié."))
        scroll.addView(root)
        return scroll
    }
}
