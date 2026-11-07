package com.orion.assistant

import android.content.Context
import android.content.Intent
import android.provider.Settings
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

class OrionActionExecutor(private val context: Context) {
    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace("\\p{Mn}+".toRegex(), "").trim()

    fun executeIfRequested(action: JSONObject?): String? {
        if (action == null) return null
        return when (action.optString("type")) {
            "open_settings" -> {
                val intent = when (action.optString("target")) {
                    "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
                    "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    "system" -> Intent(Settings.ACTION_SETTINGS)
                    else -> return "Action refusée : catégorie de paramètres non reconnue."
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                "J'ai ouvert les paramètres demandés."
            }
            "open_app" -> openApp(action.optString("app"))
            else -> "Action non autorisée ou non prise en charge."
        }
    }

    private fun openApp(requested: String): String {
        if (requested.isBlank()) return "Nom d'application manquant."
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val target = normalize(requested)
        val matches = pm.queryIntentActivities(launcher, 0)
        val resolved = matches.firstOrNull {
            normalize(it.loadLabel(pm).toString()) == target
        } ?: matches.firstOrNull {
            normalize(it.loadLabel(pm).toString()).contains(target)
        } ?: return "Je n'ai pas trouvé l'application « $$requested » parmi les applications visibles."
        val launch = pm.getLaunchIntentForPackage(resolved.activityInfo.packageName)
            ?: return "Cette application ne fournit pas de raccourci de lancement."
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return "Application ouverte : $${resolved.loadLabel(pm)}."
    }
}
