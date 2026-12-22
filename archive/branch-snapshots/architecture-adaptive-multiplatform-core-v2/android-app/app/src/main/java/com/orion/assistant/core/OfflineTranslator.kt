package com.orion.assistant.core

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Traduction neuronale anglais/français sur l'appareil.
 * Le modèle de langue est téléchargé une première fois par ML Kit,
 * puis la traduction fonctionne hors connexion tant que le modèle est conservé.
 */
object OfflineTranslator {
    enum class Direction(val label: String, val source: String, val target: String) {
        EN_TO_FR("Anglais → Français", TranslateLanguage.ENGLISH, TranslateLanguage.FRENCH),
        FR_TO_EN("Français → Anglais", TranslateLanguage.FRENCH, TranslateLanguage.ENGLISH)
    }

    fun translate(text: String, direction: Direction): String {
        require(text.isNotBlank()) { "Saisis un texte à traduire." }
        require(text.length <= 5000) { "Le texte est trop long (maximum 5 000 caractères)." }

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(direction.source)
            .setTargetLanguage(direction.target)
            .build()
        val client = Translation.getClient(options)
        return try {
            // Sans exigence Wi-Fi : l'utilisateur peut choisir son réseau.
            Tasks.await(client.downloadModelIfNeeded(DownloadConditions.Builder().build()))
            Tasks.await(client.translate(text.trim()))
        } finally {
            client.close()
        }
    }
}
