package com.orion.assistant

import android.content.Context
import java.text.Normalizer
import java.util.Locale

/** La mémoire personnelle est facultative et n'enregistre que les demandes explicites. */
class PersonalMemoryPolicy(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("orion_privacy", Context.MODE_PRIVATE)

    fun isEnabled(): Boolean = prefs.getBoolean("personal_memory_enabled", false)
    fun setEnabled(enabled: Boolean) { prefs.edit().putBoolean("personal_memory_enabled", enabled).apply() }

    fun validate(raw: String): String? {
        val value = raw.trim().take(2000)
        if (value.isBlank()) return "Le souvenir est vide."
        if (!isEnabled()) return "La mémoire personnelle est désactivée. Active-la dans les réglages avant d'enregistrer un souvenir."
        val normalized = normalize(value)
        val forbidden = listOf(
            "mot de passe", "password", "code pin", "code puk", "otp",
            "numero de carte", "cvv", "cryptogramme", "cle privee", "private key",
            "phrase de recuperation", "secret api", "access token", "adresse exacte",
            "adresse de la maison", "numero de telephone", "carte d'identite",
            "passeport", "compte bancaire", "diagnostic medical", "dossier medical",
            "medicament", "traitement medical", "position exacte", "localisation exacte"
        )
        return if (forbidden.any { normalized.contains(it) }) {
            "Je ne conserve pas les mots de passe, codes, clés privées, données de paiement ou informations personnelles sensibles."
        } else null
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ").trim()
}
