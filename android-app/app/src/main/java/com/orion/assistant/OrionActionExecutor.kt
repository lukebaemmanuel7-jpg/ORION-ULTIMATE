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

    fun executeIfRequested(action: JSONObject?, userRequest: String): String? {
        if (action == null) return null
        val request = normalize(userRequest)
        // Ne déclenche une action que si la demande commence par un impératif explicite.
        // Cela bloque les formulations négatives ou les actions simplement citées.
        val explicitCommand = Regex("^(?:s il te plait )?(?:(?:peux-tu|peut-on|pourrais-tu) )?(?:ouvre|ouvrir|lance|lancer|demarre|demarrer)\\b")
        if (!explicitCommand.containsMatchIn(request)) return null
        return try {
            when (action.optString("type")) {
                "open_settings" -> {
                    val target = action.optString("target")
                    val targetMentioned = when (target) {
                        "wifi" -> request.contains("wifi") || request.contains("wi fi")
                        "bluetooth" -> request.contains("bluetooth")
                        "system" -> request.contains("parametres") || request.contains("reglages") || request.contains("systeme")
                        else -> false
                    }
                    if (!targetMentioned) return null
                    openSettings(target)
                }
                "open_app" -> {
                    val app = action.optString("app")
                    if (app.isBlank() || !request.contains(normalize(app))) return null
                    openApp(app)
                }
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
