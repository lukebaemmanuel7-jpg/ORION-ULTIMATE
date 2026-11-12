package com.orion.assistant

import java.text.Normalizer
import java.util.Locale

/**
 * Garde vocale locale : activation, veille et reprise de session.
 * Les commandes d'activation et de veille sont reconnues avec ou sans « ORION ».
 */
internal class WakePhraseGate {
    data class Decision(
        val accepted: Boolean,
        val command: String = "",
        val activated: Boolean = false,
        val suspended: Boolean = false
    )

    private var armedUntilMs: Long = 0L
    private var sleeping = false

    fun evaluate(raw: String, enabled: Boolean, nowMs: Long): Decision {
        if (raw.isBlank()) return Decision(accepted = false)

        val normalized = normalize(raw)
        val sleepPhrase = findPhrase(normalized, SLEEP_PHRASES)
        if (sleepPhrase != null) {
            sleeping = true
            armedUntilMs = 0L
            return Decision(accepted = false, suspended = true)
        }

        val activation = findPhrase(normalized, ACTIVATION_PHRASES)
        if (sleeping && activation == null) return Decision(accepted = false)

        if (!enabled && !sleeping) {
            return Decision(accepted = true, command = raw)
        }

        if (activation != null) {
            val remainder = raw.substring(rawPrefixEnd(raw, activation))
                .trimStart()
                .trimStart(',', ':', ';', '.', '!', '?', '-', '—')
                .trim()
            sleeping = false
            armedUntilMs = nowMs + ARM_WINDOW_MS
            return if (remainder.isBlank()) {
                Decision(accepted = false, activated = true)
            } else {
                armedUntilMs = 0L
                Decision(accepted = true, command = remainder, activated = true)
            }
        }

        if (sleeping) return Decision(accepted = false)
        if (armedUntilMs > 0L && nowMs <= armedUntilMs) {
            armedUntilMs = 0L
            return Decision(accepted = true, command = raw)
        }
        armedUntilMs = 0L
        return Decision(accepted = false)
    }

    private fun findPhrase(normalized: String, phrases: List<String>): String? =
        phrases.firstOrNull { phrase -> normalized == phrase || normalized.startsWith("$phrase ") }

    /** Finds the exact raw-text boundary corresponding to a normalized phrase. */
    private fun rawPrefixEnd(raw: String, phrase: String): Int {
        for (end in 1..raw.length) {
            if (normalize(raw.substring(0, end)) == phrase) return end
        }
        return raw.length
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    companion object {
        const val ARM_WINDOW_MS = 12_000L

        private fun withOrionPrefix(phrases: List<String>): List<String> =
            phrases.flatMap { phrase -> listOf(phrase, "orion $phrase") }
                .distinct()
                .sortedByDescending { it.length }

        // Formulations naturelles d'ouverture, chacune avec et sans « ORION ».
        private val ACTIVATION_PHRASES = withOrionPrefix(listOf(
            "reveille toi",
            "reveil toi",
            "active la session",
            "active toi",
            "demarre la session",
            "demarre orion",
            "demarre",
            "ouverture de la session",
            "ouverture",
            "mise en marche",
            "activation"
        ))

        // Commandes explicites de mise en veille ; les mots ambigus comme « silence »
        // restent réservés à l'interruption de la synthèse vocale.
        private val SLEEP_PHRASES = withOrionPrefix(listOf(
            "mets toi en veille",
            "mise en veille",
            "dors",
            "repose toi",
            "suspends la session",
            "ferme la session",
            "termine la session",
            "arrete la session",
            "cloture la session",
            "mets la session en pause",
            "pause la session",
            "on reprend plus tard"
        ))
    }
}
