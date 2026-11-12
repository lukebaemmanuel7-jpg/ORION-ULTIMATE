package com.orion.assistant

import java.text.Normalizer
import java.util.Locale

/**
 * Garde vocale locale : le mode micro continu attend la phrase d'activation
 * avant d'envoyer une commande à ORION. L'armement est temporaire (12 s).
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
        val normalized = normalize(raw)
        val wakePhrase = "orion reveille toi"
        if (normalized.startsWith(wakePhrase)) {
            armedUntilMs = nowMs + ARM_WINDOW_MS
            val command = raw.replaceFirst(
                Regex("(?i)^\\s*orion\\s+r[eé]veille[- ]toi\\b[\\s,:;.!?-]*"),
                ""
            ).trim()
            return if (command.isBlank()) {
                Decision(accepted = false, activated = true)
            } else {
                armedUntilMs = 0L
                Decision(accepted = true, command = command, activated = true)
            }
        }
        if (armedUntilMs > 0L && nowMs <= armedUntilMs) {
            armedUntilMs = 0L
            return Decision(accepted = raw.isNotBlank(), command = raw)
        }
        return Decision(accepted = false)
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    companion object {
        const val ARM_WINDOW_MS = 12_000L
    }
}
