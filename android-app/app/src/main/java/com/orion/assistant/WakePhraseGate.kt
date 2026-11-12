package com.orion.assistant

import java.text.Normalizer
import java.util.Locale

/**
 * Garde vocale locale : plusieurs formulations explicites peuvent activer ORION.
 * L'activation ouvre une fenêtre de 12 secondes pour une commande complémentaire.
 */
internal class WakePhraseGate {
    data class Decision(
        val accepted: Boolean,
        val command: String = "",
        val activated: Boolean = false
    )

    private var armedUntilMs: Long = 0L

    fun evaluate(raw: String, enabled: Boolean, nowMs: Long): Decision {
        if (!enabled) return Decision(accepted = raw.isNotBlank(), command = raw)
        if (raw.isBlank()) return Decision(accepted = false)

        val normalized = normalize(raw)
        val activation = ACTIVATION_PHRASES.firstOrNull { phrase ->
            normalized == phrase || normalized.startsWith("$phrase ")
        }

        if (activation != null) {
            val remainder = raw.substring(rawPrefixEnd(raw, activation))
                .trimStart()
                .trimStart(',', ':', ';', '.', '!', '?', '-', '—')
                .trim()
            armedUntilMs = nowMs + ARM_WINDOW_MS
            return if (remainder.isBlank()) {
                Decision(accepted = false, activated = true)
            } else {
                armedUntilMs = 0L
                Decision(accepted = true, command = remainder, activated = true)
            }
        }

        if (armedUntilMs > 0L && nowMs <= armedUntilMs) {
            armedUntilMs = 0L
            return Decision(accepted = true, command = raw)
        }
        armedUntilMs = 0L
        return Decision(accepted = false)
    }

    /** Finds the exact raw-text boundary corresponding to a normalized activation phrase. */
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

        // Longest phrases first, to avoid matching a shorter prefix prematurely.
        private val ACTIVATION_PHRASES = listOf(
            "orion reveille toi",
            "orion reveil toi",
            "orion active la session",
            "active la session orion",
            "ouverture de la session",
            "demarre la session",
            "demarre orion",
            "mise en marche orion",
            "mise en marche",
            "active la session",
            "active toi",
            "reveille toi",
            "reveil toi",
            "ouverture",
            "activation"
        ).sortedByDescending { it.length }
    }
}
