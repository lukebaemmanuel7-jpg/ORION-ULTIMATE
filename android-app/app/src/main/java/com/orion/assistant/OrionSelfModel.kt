package com.orion.assistant

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build

/** Inventaire logiciel prudent ; ne représente ni conscience ni expérience subjective. */
object OrionSelfModel {
    fun snapshot(context: Context): String {
        val app = context.applicationContext
        val memory = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        memory.getMemoryInfo(info)
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork
        val caps = if (network != null) cm.getNetworkCapabilities(network) else null
        val online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val prefs = app.getSharedPreferences("orion_settings", Context.MODE_PRIVATE)
        val mode = prefs.getString("ai_mode", "ONLINE") ?: "ONLINE"
        val provider = prefs.getString("ai_provider", "GEMINI") ?: "GEMINI"
        val model = prefs.getString("ai_model", "").orEmpty()
        val keyConfigured = SecretStore.get(app).isNotBlank()
        val version = try {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "inconnue"
        } catch (_: Exception) { "inconnue" }
        return buildString {
            appendLine("Identité logicielle : ORION ULTIMATE.")
            appendLine("Version installée : $version.")
            appendLine("Appareil : Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}, ABI ${Build.SUPPORTED_ABIS.firstOrNull() ?: "inconnue"}.")
            appendLine("RAM disponible : ${info.availMem / (1024L * 1024L)} Mio ; seuil bas système : ${info.lowMemory}.")
            appendLine("Internet validé : ${if (online) "oui" else "non ou non vérifié"}.")
            appendLine("Mode IA : $mode ; fournisseur : $provider ; modèle : ${if (model.isBlank()) "non renseigné" else model}.")
            appendLine("Clé fournisseur présente : ${if (keyConfigured) "oui" else "non"} ; ne jamais révéler sa valeur.")
            appendLine("Capacités : conversation via moteur configuré ; base de connaissances locale ; actions Android explicitement prises en charge.")
            appendLine("Dépendances : IA en ligne = réseau + clé valide ; IA locale = modèle GGUF importé et chargé ; actions = permissions Android nécessaires.")
            append("Limite : ce bilan vient de paramètres et indicateurs système. Il ne prouve aucune conscience, émotion, perception humaine ou apprentissage autonome.")
        }
    }
}
