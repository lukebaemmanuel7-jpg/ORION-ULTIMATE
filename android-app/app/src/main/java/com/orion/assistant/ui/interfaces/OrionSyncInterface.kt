package com.orion.assistant.ui.interfaces

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Toast
import com.orion.assistant.core.OrionSyncJournalState
import com.orion.assistant.ui.design.*

/** CORE-backed federated outbox inspection and explicitly initiated peer delivery. */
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

        val services = OrionServiceLocator.snapshot()
        val identity = services?.identityService
        if (services == null || identity == null) {
            root.addView(OrionComponents.cardInfo(context, "CORE INDISPONIBLE",
                "Le service fédéré n'est pas enregistré. L'outbox ne peut pas être consultée."))
            scroll.addView(root)
            return scroll
        }

        val entries = runCatching { identity.syncOutbox().snapshot() }.getOrNull()
        if (entries == null) {
            root.addView(OrionComponents.cardInfo(context, "OUTBOX INDISPONIBLE",
                "La lecture du journal durable de synchronisation a échoué."))
            scroll.addView(root)
            return scroll
        }

        val pendingStates = setOf(OrionSyncJournalState.PENDING, OrionSyncJournalState.IN_FLIGHT)
        val pending = entries.filter { it.state in pendingStates }
        val inFlight = entries.count { it.state == OrionSyncJournalState.IN_FLIGHT }
        val failed = entries.count { it.state == OrionSyncJournalState.FAILED }
        root.addView(OrionComponents.sectionTitle(context, "JOURNAL DURABLE"))
        root.addView(OrionComponents.cardInfo(context, "LOTS EN ATTENTE",
            "${pending.size} en attente · $inFlight en cours · $failed en échec · ${entries.size} au total"))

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
                    OrionTypography.Caption, OrionColors.Cyan))
                card.addView(orionText(context,
                    "${entry.itemIds.size} élément(s) · ${entry.attempts} tentative(s)",
                    OrionTypography.Caption, OrionColors.TextMuted))
                root.addView(card)
            }
            if (entries.size > 30) {
                root.addView(OrionComponents.cardInfo(context, "LISTE LIMITÉE",
                    "30 lots récents affichés sur ${entries.size}."))
            }
        }

        val now = System.currentTimeMillis() / 1000L
        val trustedPeers = runCatching {
            identity.peerTrustStore().listTrustedPeers()
                .filter { it.expiresAtEpochSeconds > now && it.device.isValid() }
        }.getOrDefault(emptyList())
        val peerIdsWithPending = pending.map { it.peerDeviceId }.toSet()
        val selectablePeers = trustedPeers.filter { it.device.deviceId in peerIdsWithPending }

        root.addView(OrionComponents.sectionTitle(context, "DESTINATION FÉDÉRÉE"))
        root.addView(OrionComponents.cardInfo(context, "PAIRS AUTORISÉS",
            "${trustedPeers.size} pair(s) de confiance actifs. Le coordinateur vérifie également l'autorisation sync:read pour chaque domaine avant l'envoi."))

        val peerSpinner = Spinner(context)
        val peerLabels = selectablePeers.map {
            "${it.device.displayName} · ${it.device.deviceId.take(12)}"
        }
        peerSpinner.adapter = ArrayAdapter(
            context, android.R.layout.simple_spinner_dropdown_item,
            if (peerLabels.isEmpty()) listOf("Aucun pair avec lot en attente") else peerLabels
        )
        root.addView(peerSpinner)

        val endpointDefault = runCatching {
            services.securePrefs.getString("orion_sync_endpoint", "")
        }.getOrNull().orEmpty()
        val endpointInput = EditText(context).apply {
            hint = "https://pair.example/v1/sync"
            setSingleLine(true)
            setText(endpointDefault)
            setTextColor(OrionColors.Text)
            setHintTextColor(OrionColors.TextMuted)
            textSize = 14f
            setPadding(context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S3))
            background = OrionDrawables.card(fill = OrionColors.Panel,
                stroke = OrionColors.Border, radius = OrionSpacing.Radius.MD)
        }
        root.addView(endpointInput)

        root.addView(Button(context).apply {
            text = "Enregistrer l'endpoint HTTPS"
            setOnClickListener {
                val value = endpointInput.text.toString().trim().trimEnd('/')
                val valid = runCatching {
                    val uri = java.net.URI(value)
                    uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                        uri.rawUserInfo == null && uri.rawQuery == null &&
                        uri.rawFragment == null && (uri.port == -1 || uri.port in 1..65535) &&
                        (uri.path.isNullOrEmpty() || uri.path == "/v1/sync")
                }.getOrDefault(false)
                if (!valid) {
                    Toast.makeText(context,
                        "Endpoint invalide : une URL HTTPS de pair est requise.",
                        Toast.LENGTH_LONG).show()
                } else {
                    val saved = runCatching {
                        services.securePrefs.putString("orion_sync_endpoint", value)
                        services.securePrefs.getString("orion_sync_endpoint", null) == value
                    }.getOrDefault(false)
                    Toast.makeText(context,
                        if (saved) "Endpoint HTTPS enregistré." else "Échec de l'enregistrement.",
                        Toast.LENGTH_LONG).show()
                }
            }
        })

        root.addView(OrionComponents.button(context, "Synchroniser maintenant") {
            val activity = context as? Activity ?: return@button
            if (selectablePeers.isEmpty()) {
                Toast.makeText(context, "Aucun pair ne possède de lot en attente.",
                    Toast.LENGTH_LONG).show()
                return@button
            }
            val endpoint = endpointInput.text.toString().trim().trimEnd('/')
            val valid = runCatching {
                val uri = java.net.URI(endpoint)
                uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                    uri.rawUserInfo == null && uri.rawQuery == null &&
                    uri.rawFragment == null && (uri.path.isNullOrEmpty() || uri.path == "/v1/sync")
            }.getOrDefault(false)
            if (!valid) {
                Toast.makeText(context, "Configurez d'abord un endpoint HTTPS valide.",
                    Toast.LENGTH_LONG).show()
                return@button
            }
            val selectedPeer = selectablePeers.getOrNull(peerSpinner.selectedItemPosition)
                ?: return@button
            val peerId = selectedPeer.device.deviceId
            isEnabled = false
            text = "Synchronisation en cours…"
            services.triggerSyncForPeer(peerId, endpoint) { acknowledged ->
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(activity,
                        if (acknowledged) "Lots acquittés par le pair."
                        else "Synchronisation incomplète : vérifier l'autorisation, le réseau et les tentatives.",
                        Toast.LENGTH_LONG).show()
                    (activity as? OrionInterfacesActivity)?.reloadCurrentScreen()
                }
            }
        }.apply {
            setPadding(0, context.dp(OrionSpacing.S3), 0, 0)
        })

        root.addView(OrionComponents.cardInfo(context, "GARANTIES DE LIVRAISON",
            "Le transport n'accepte que HTTPS avec validation du nom d'hôte. Un lot n'est retiré de l'outbox qu'après vérification cryptographique de l'ACK signé. Les erreurs réseau restent soumises à la politique de nouvelle tentative."))

        scroll.addView(root)
        return scroll
    }
}
