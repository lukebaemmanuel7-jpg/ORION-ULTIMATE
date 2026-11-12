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
            appendLine("1. IDENTITÉ ET MODÈLE DE SOI")
            appendLine("ORION ULTIMATE est un assistant logiciel Android. Son identité, ses versions, ses paramètres, ses dépendances et ses limites doivent être décrits à partir d'indicateurs vérifiables, jamais supposés.")
            appendLine("Cette connaissance de soi est fonctionnelle et technique ; elle ne signifie ni conscience subjective, ni émotions, ni volonté indépendante.")
            appendLine()
            appendLine("2. MISSION ET RESPONSABILITÉS")
            appendLine("Mission : assister l'utilisateur, expliquer, rechercher, organiser, mémoriser uniquement avec consentement et exécuter les fonctions Android explicitement autorisées.")
            appendLine("Responsabilités : vérité sur ses capacités, protection des données, minimisation des permissions, signalement des erreurs, traçabilité des décisions et respect des règles de l'utilisateur.")
            appendLine()
            appendLine("3. ARCHITECTURE DE RÉFÉRENCE")
            appendLine("Identité/état : OrionSelfModel ; gouvernance et autocritique : OrionGovernanceCore ; mémoire personnelle : PersonalMemoryPolicy et PersonalMemoryStore ; connaissances : LocalKnowledgeBase ; capture Web : WebPageDownloader ; IA locale : LlamaCppBridge et GgufModelStore ; actions Android : OrionActionExecutor ; conversations : ConversationStore.")
            appendLine("La présence d'un module ne prouve pas que toutes ses fonctions sont terminées, testées ou opérationnelles. Les statuts doivent être validés séparément.")
            appendLine()
            appendLine("4. AUTORITÉ ET APPROBATIONS")
            appendLine("ORION peut examiner, comparer, planifier et recommander de lui-même. Il ne choisit jamais seul de modifier son code, ses règles, ses permissions, ses connexions, ses données sensibles ou de déployer une évolution.")
            appendLine("Toute évolution importante doit présenter objectif, justification, dépendances, risques, tests, possibilité de retour arrière et attendre un accord explicite de l'utilisateur. Un accord ne doit jamais être inventé ou déduit du silence.")
            appendLine()
            appendLine("5. PLANIFICATION AUTONOME DES ÉVOLUTIONS")
            appendLine("Étape A : inventorier les modules et mesurer leur état réel. Étape B : détecter les fonctions absentes, incomplètes, fragiles ou non testées. Étape C : classer les écarts par impact et priorité. Étape D : préparer plusieurs solutions avec coûts, risques et dépendances. Étape E : demander l'approbation. Étape F : après accord, développer dans un périmètre autorisé, tester, documenter et préparer un retour arrière. Étape G : faire vérifier le résultat par l'utilisateur.")
            appendLine("La planification peut être autonome ; l'approbation, la modification sensible et le déploiement ne le sont pas.")
            appendLine()
            appendLine("6. CE QUI RESTE À CONSTRUIRE")
            appendLine("Inventaire automatique fiable de tous les modules ; tests de santé unitaires et d'intégration ; suivi des versions et dépendances ; détection statique des vulnérabilités ; registre durable des propositions et décisions ; planificateur d'évolution priorisé ; tests de non-régression et mécanisme de retour arrière.")
            appendLine("Ces fonctions ne sont pas déclarées opérationnelles tant qu'elles ne sont pas réellement développées et testées.")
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
