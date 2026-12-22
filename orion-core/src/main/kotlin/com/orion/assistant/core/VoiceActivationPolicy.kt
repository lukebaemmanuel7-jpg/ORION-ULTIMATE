package com.orion.assistant.core

import java.text.Normalizer
import java.util.Locale

/** Deterministic wake/sleep phrase policy. It never captures audio or executes actions. */
object VoiceActivationPolicy {
    enum class State { STANDBY, ACTIVE }
    enum class Event { NONE, WAKE, SLEEP }
    data class Decision(val event: Event, val state: State, val command: String = "")

    private val wakePhrases = listOf(
        "orion reveille toi", "reveille toi", "orion reveille", "reveille orion",
        "orion demarre", "demarre orion", "orion ecoute", "ecoute orion",
        "orion active toi", "active toi orion", "bonjour orion", "salut orion",
        "orion wake up", "wake up orion", "hey orion", "hello orion",
        "orion start listening", "start listening orion"
    ).sortedByDescending { it.length }

    private val sleepPhrases = listOf(
        "orion mets toi en veille", "mets toi en veille", "orion passe en veille",
        "passe en veille", "orion endors toi", "endors toi", "orion bonne nuit",
        "orion veille", "veille orion", "orion go to sleep", "go to sleep orion",
        "good night orion", "orion sleep", "sleep orion"
    ).sortedByDescending { it.length }

    fun normalize(input: String): String = Normalizer.normalize(
        input.lowercase(Locale.FRENCH), Normalizer.Form.NFD
    ).replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[’']"), " ")
        .replace(Regex("[^a-z0-9 ]+"), " ")
        .trim().replace(Regex("\\s+"), " ")

    fun evaluate(
        input: String,
        current: State,
        additionalWakePhrases: Collection<String> = emptyList()
    ): Decision {
        val value = normalize(input)
        if (value.isBlank()) return Decision(Event.NONE, current)
        val sleep = matchingPrefix(value, sleepPhrases)
        if (sleep != null && current == State.ACTIVE) return Decision(Event.SLEEP, State.STANDBY)
        if (current == State.STANDBY) {
            val custom = additionalWakePhrases.asSequence()
                .take(32)
                .map(::normalize)
                .filter { it.length in 3..64 && it.split(" ").size <= 8 }
                .distinct()
                .toList()
            val wake = matchingPrefix(value, (wakePhrases + custom).distinct().sortedByDescending { it.length })
                ?: return Decision(Event.NONE, current)
            return Decision(Event.WAKE, State.ACTIVE, value.removePrefix(wake).trim())
        }
        return Decision(Event.NONE, current)
    }

    private fun matchingPrefix(value: String, phrases: List<String>): String? =
        phrases.firstOrNull { value == it || value.startsWith("$it ") }
}
