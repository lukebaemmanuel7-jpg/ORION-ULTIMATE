package com.orion.assistant

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/** Audit local non destructif : ORION critique et propose, sans s'auto-modifier. */
object OrionGovernanceCore {
    private const val PREFS = "orion_governance"
    private const val LOG_KEY = "audit_history"
    private const val MAX_LOG = 12

    fun snapshot(context: Context): String {
        val p = context.getSharedPreferences("orion_settings", Context.MODE_PRIVATE)
        val mode = p.getString("ai_mode", "ONLINE") ?: "ONLINE"
        val provider = p.getString("ai_provider", "GEMINI") ?: "GEMINI"
        val model = p.getString("ai_model", "").orEmpty()
        val online = hasValidatedNetwork(context)
        val memoryOn = PersonalMemoryPolicy(context).isEnabled()
        return buildString {
            appendLine("GOUVERNANCE : l'utilisateur conserve l'autorité finale.")
            appendLine("Mode=" + mode + " ; fournisseur=" + provider + " ; modèle=" + model.ifBlank { "non renseigné" } + " ; réseau validé=" + online + ".")
            appendLine("Mémoire personnelle=" + if (memoryOn) "activée avec consentement." else "désactivée par défaut.")
            appendLine("ORION peut diagnostiquer et proposer ; aucune modification du code, permission ou action externe sans approbation explicite.")
            append("Limite actuelle : l'application ne peut pas auditer statiquement l'intégralité de ses propres fichiers APK depuis son interface.")
        }
    }

    private fun hasValidatedNetwork(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        return caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun runSelfCritique(context: Context): String {
        val p = context.getSharedPreferences("orion_settings", Context.MODE_PRIVATE)
        val mode = p.getString("ai_mode", "ONLINE") ?: "ONLINE"
        val provider = p.getString("ai_provider", "GEMINI") ?: "GEMINI"
        val model = p.getString("ai_model", "").orEmpty()
        val online = hasValidatedNetwork(context)
        val memoryOn = PersonalMemoryPolicy(context).isEnabled()
        val strengths = listOf(
            "Les permissions Android restent contrôlées par l'application et le système.",
            "La mémoire personnelle est désactivée par défaut.",
            "Les connexions au moteur IA utilisent HTTPS."
        )
        val findings = mutableListOf<String>()
        if (mode.equals("ONLINE", true) && !online) findings += "BLOCAGE : mode en ligne sélectionné, mais aucune connexion Internet validée détectée."
        if (mode.equals("ONLINE", true) && model.isBlank()) findings += "CONFIGURATION : identifiant de modèle non renseigné dans les préférences détectées."
        if (provider.isBlank()) findings += "CONFIGURATION : fournisseur IA non renseigné."
        if (mode.equals("LOCAL", true) || mode.equals("OFFLINE", true)) findings += "À VÉRIFIER : présence, chargement et compatibilité RAM du modèle GGUF local."
        if (!memoryOn) findings += "OPTION INACTIVE : mémoire personnelle désactivée. Ce choix protège la vie privée et n'est pas une faille."
        findings += "LIMITE D'AUDIT : pas encore d'analyse statique complète du code APK ni de tests automatiques de chaque module depuis l'application."
        findings += "AUTOMATISATION : l'autocritique est déclenchée à la demande ; aucune surveillance permanente n'est active."
        val report = buildString {
            appendLine("BILAN D'AUTOCRITIQUE ORION")
            appendLine("Android " + Build.VERSION.RELEASE + " • " + (Build.SUPPORTED_ABIS.firstOrNull() ?: "ABI inconnue"))
            appendLine()
            appendLine("POINTS SOLIDES")
            strengths.forEach { appendLine("• " + it) }
            appendLine()
            appendLine("FAIBLESSES, BLOCAGES ET LIMITES")
            findings.forEachIndexed { i, item -> appendLine((i + 1).toString() + ". " + item) }
            appendLine()
            appendLine("PLAN D'AMÉLIORATION PROPOSÉ")
            appendLine("1. Inventorier chaque module et son état réellement vérifiable.")
            appendLine("2. Ajouter des tests de santé non destructifs pour chaque module.")
            appendLine("3. Classer les blocages par gravité, fréquence et impact.")
            appendLine("4. Proposer des corrections avec justification, risques et dépendances.")
            appendLine("5. Tester chaque correction et conserver un journal avec retour arrière.")
            appendLine()
            append("GARDE-FOU : ORION peut se critiquer et proposer, mais ne peut pas s'accorder des droits, réécrire ses règles ou se déployer seul.")
        }
        save(context, report)
        return report
    }

    private fun save(context: Context, report: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = try { JSONArray(prefs.getString(LOG_KEY, "[]")) } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        next.put(JSONObject().put("time", System.currentTimeMillis()).put("report", report))
        for (i in 0 until minOf(old.length(), MAX_LOG - 1)) next.put(old.optJSONObject(i) ?: JSONObject())
        prefs.edit().putString(LOG_KEY, next.toString()).apply()
    }

    fun history(context: Context): String {
        val arr = try { JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LOG_KEY, "[]")) }
            catch (_: Exception) { JSONArray() }
        if (arr.length() == 0) return ""
        return buildString {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                appendLine("AUDIT " + (i + 1) + " • " + item.optLong("time"))
                appendLine(item.optString("report"))
                appendLine()
            }
        }.take(12000)
    }
}
