package com.orion.assistant.core

import android.content.Context
import java.text.Normalizer
import java.util.Locale

/**
 * Règles de mémorisation personnelle : aucun profilage silencieux.
 * Un fait personnel n'est conservé que sur demande explicite de l'utilisateur.
 * Les secrets d'accès et données financières très sensibles sont refusés.
 */
class PersonalMemoryPolicy(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("orion_privacy", Context.MODE_PRIVATE)

    fun isPersonalMemoryEnabled(): Boolean = prefs.getBoolean(KEY_PERSONAL_MEMORY, false)

    fun setPersonalMemoryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PERSONAL_MEMORY, enabled).apply()
    }

    fun validateExplicitFact(raw: String): Validation {
        val value = raw.trim().take(2000)
        if (value.isBlank()) return Validation.Rejected("Le souvenir est vide.")
        val normalized = normalize(value)
        val forbidden = listOf(
            "mot de passe", "password", "code pin", "code puk", "code de verification",
            "code a usage unique", "otp", "numero de carte", "cvv", "cryptogramme",
            "cle privee", "private key", "phrase de recuperation", "seed phrase",
            "secret api", "token d'acces", "access token", "adresse exacte", "adresse de la maison",
            "numero de telephone", "adresse email", "adresse e mail", "courriel", "email",
            "date de naissance", "carte d'identite", "passeport", "numero d'identite",
            "compte bancaire", "iban", "diagnostic medical", "dossier medical",
            "medicament", "traitement medical", "position exacte", "localisation exacte"
        )
        if (forbidden.any { normalized.contains(it) }) {
            return Validation.Rejected("Je ne conserve pas les mots de passe, codes, clés privées ou données de paiement.")
        }
        if (!isPersonalMemoryEnabled()) {
            return Validation.Rejected("La mémoire personnelle est désactivée dans les réglages de confidentialité.")
        }
        return Validation.Accepted(value)
    }

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("\\s+"), " ").trim()

    sealed class Validation {
        data class Accepted(val value: String) : Validation()
        data class Rejected(val reason: String) : Validation()
    }

    companion object { private const val KEY_PERSONAL_MEMORY = "personal_memory_enabled" }
}
