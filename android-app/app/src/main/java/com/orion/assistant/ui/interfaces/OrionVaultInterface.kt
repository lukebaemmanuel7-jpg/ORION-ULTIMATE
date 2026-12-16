package com.orion.assistant.ui.interfaces

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.orion.assistant.ui.design.*

/**
 * Vault screen: read-only inventory of existing encrypted stores.
 * Secret values are never rendered and no parallel storage is created.
 */
object OrionVaultInterface {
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
        root.addView(orionText(context, "VAULT", OrionTypography.H1, OrionColors.Text))
        val services = OrionServiceLocator.snapshot()
        if (services == null) {
            root.addView(OrionComponents.cardInfo(context, "SERVICES INDISPONIBLES",
                "Le CORE hôte n'est pas initialisé. L'état du stockage ne peut pas être vérifié."))
            scroll.addView(root)
            return scroll
        }

        root.addView(OrionComponents.sectionTitle(context, "PRÉFÉRENCES CHIFFRÉES"))
        val storageCheck = runCatching {
            services.securePrefs.getString("personal_memory_enabled", null)
            true
        }
        root.addView(OrionComponents.cardInfo(context,
            if (storageCheck.getOrDefault(false)) "MAGASIN ACCESSIBLE" else "MAGASIN NON VÉRIFIÉ",
            if (storageCheck.isSuccess)
                "Préférences existantes accessibles. Le magasin utilise AES-256-GCM et une clé Android Keystore non exportable."
            else "La lecture du magasin chiffré a échoué. Aucun état n'est supposé."))

        val memoryEnabled = runCatching {
            services.securePrefs.getBoolean("personal_memory_enabled", false)
        }
        root.addView(OrionComponents.cardInfo(context, "MÉMOIRE PERSONNELLE",
            memoryEnabled.fold({ if (it) "Activée" else "Désactivée" }, { "État indisponible" })))

        val tokenPresent = runCatching {
            !services.securePrefs.getString("termux_bridge_token", null).isNullOrBlank()
        }
        root.addView(OrionComponents.cardInfo(context, "JETON DE LIAISON TERMUX",
            tokenPresent.fold({ if (it) "Présent · valeur masquée" else "Non enregistré" },
                { "État indisponible" })))

        val endpoint = runCatching {
            services.securePrefs.getString("orion_sync_endpoint", null)
        }
        root.addView(OrionComponents.cardInfo(context, "ENDPOINT DE SYNCHRONISATION",
            endpoint.fold({ it ?: "Non configuré" }, { "Lecture impossible" })))

        root.addView(OrionComponents.sectionTitle(context, "DÉPÔTS CHIFFRÉS"))
        val stats = OrionStatsProvider.snapshot()
        root.addView(OrionComponents.cardInfo(context, "MÉMOIRE STRUCTURÉE",
            "Enregistrements : ${OrionStatsProvider.format(stats.memoryCount)}"))
        root.addView(OrionComponents.cardInfo(context, "CONNAISSANCES",
            "Enregistrements : ${OrionStatsProvider.format(stats.knowledgeCount)}"))
        root.addView(OrionComponents.cardInfo(context, "HISTORIQUE CONVERSATIONNEL",
            "Conversations indexées : ${OrionStatsProvider.format(stats.conversationCount)}"))

        root.addView(OrionComponents.sectionTitle(context, "MODÈLES LOCAUX"))
        val activeModel = java.io.File(java.io.File(context.filesDir, "models"), "active.gguf")
        root.addView(OrionComponents.cardInfo(context, "MODÈLE GGUF ACTIF",
            if (activeModel.isFile) "${activeModel.name} · ${activeModel.length() / (1024L * 1024L)} Mo"
            else "Aucun modèle actif détecté"))

        root.addView(OrionComponents.sectionTitle(context, "IDENTITÉ & CONFIANCE"))
        val identity = runCatching { services.identityService.existingIdentity() }.getOrNull()
        root.addView(OrionComponents.cardInfo(context, "IDENTITÉ FÉDÉRÉE",
            if (identity == null) "Aucune identité locale provisionnée"
            else "Identité locale présente · détails cryptographiques masqués"))
        val peers = runCatching { services.identityService.peerTrustStore().listTrustedPeers().size }
        root.addView(OrionComponents.cardInfo(context, "PAIRS DE CONFIANCE",
            peers.fold({ "$it pair(s) enregistré(s)" }, { "Inventaire indisponible" })))

        root.addView(OrionComponents.sectionTitle(context, "GESTION DE L'IDENTITÉ"))
        root.addView(OrionComponents.cardInfo(context, "SUPPRESSION D'IDENTITÉ NON DISPONIBLE",
            "Le CORE Android n'expose pas d'opération deleteIdentity(). Aucune commande de suppression n'est proposée et l'identité fédérée ne sera pas présentée comme supprimable. La révocation des pairs reste disponible séparément dans Profil."))

        root.addView(OrionComponents.cardInfo(context, "CONFIDENTIALITÉ",
            "Cet écran ne révèle aucune valeur secrète, n'exporte aucune clé et ne supprime aucune donnée. L'inventaire est limité aux entrées explicitement connues dans le code."))
        scroll.addView(root)
        return scroll
    }
}
