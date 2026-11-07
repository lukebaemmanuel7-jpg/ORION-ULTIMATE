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
        return try {
            when (action.optString("type")) {
                "open_settings" -> openSettings(action.optString("target"))
                "open_app" -> openApp(action.optString("app"))
                else -> "Action non autorisée ou non prise en charge."
            }
        } catch (_: SecurityException) {
            "Android a refusé cette action pour des raisons de sécurité."
        } catch (_: Exception) {
            "Je n'ai pas pu effectuer cette action sur cet appareil. La réponse IA reste disponible."
        }
    }

    private fun openSettings(target: String): String {
        val intent = when (target) {
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "system" -> Intent(Settings.ACTION_SETTINGS)
            else -> return "Action refusée : catégorie de paramètres non reconnue."
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return "J'ai ouvert les paramètres demandés."
    }

    private fun openApp(requested: String): String {
        if (requested.isBlank() || requested.length > 80) return "Nom d'application invalide."
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val target = normalize(requested)
        val matches = pm.queryIntentActivities(launcher, 0)
        // N'ouvre que le nom visible exact : évite de lancer une autre application
        // lorsque plusieurs noms partagent le même fragment.
        val resolved = matches.firstOrNull {
            normalize(it.loadLabel(pm).toString()) == target
        } ?: return "Je n'ai pas trouvé d'application portant exactement le nom « $requested » parmi les applications visibles."
        val launch = pm.getLaunchIntentForPackage(resolved.activityInfo.packageName)
            ?: return "Cette application ne fournit pas de raccourci de lancement."
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return "Application ouverte : ${resolved.loadLabel(pm)}."
    }
}
