package com.orion.assistant.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Moteur d'actions Android borné : écrans système et URL HTTPS uniquement.
 * Aucun shell, appel, SMS ou contrôle caché d'applications tierces.
 */
class OrionTaskEngine(context: Context) {
    private val app = context.applicationContext

    fun execute(raw: String): String? {
        val command = raw.trim()
        val normalized = command.lowercase().replace('’', '\'').replace(Regex("\\s+"), " ")
        val systemIntent = when (normalized) {
            "ouvre les parametres", "ouvre les paramètres", "ouvre les reglages", "ouvre les réglages",
            "affiche les parametres", "affiche les paramètres" -> Intent(Settings.ACTION_SETTINGS)
            "ouvre les parametres wifi", "ouvre les paramètres wifi", "ouvre le wifi", "reglages wifi" ->
                if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
            "ouvre les parametres bluetooth", "ouvre les paramètres bluetooth", "reglages bluetooth" ->
                if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_BLUETOOTH) else Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "ouvre les parametres de stockage", "ouvre les paramètres de stockage" ->
                Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            else -> null
        }
        if (systemIntent != null) return launch(systemIntent, "J'ouvre les paramètres Android demandés.")

        val match = Regex("^(?:ouvre|visite|affiche)\\s+(?:le\\s+site|l['’]adresse|le\\s+lien)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(command) ?: return null
        var address = match.groupValues[1].trim().trimEnd('.', ',', ';')
        if (!address.contains("://")) address = "https://$address"
        val uri = runCatching { Uri.parse(address) }.getOrNull() ?: return "Adresse invalide."
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() ||
            uri.userInfo != null || (uri.port != -1 && uri.port != 443)) {
            return "Pour des raisons de sécurité, ORION n'ouvre ici que les adresses HTTPS publiques."
        }
        return launch(Intent(Intent.ACTION_VIEW, uri), "J'ouvre le site dans le navigateur.")
    }

    private fun launch(intent: Intent, success: String): String = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(intent)
        success
    } catch (_: Exception) {
        "Android ne dispose pas d'une application compatible pour cette action."
    }
}
