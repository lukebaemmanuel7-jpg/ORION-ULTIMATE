package com.orion.assistant

import java.text.Normalizer
import java.util.Locale

/** Analyseur local de commandes de réveil et de veille. */
object VoiceCommandParser {
    fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    fun wakePhrases(language: String): List<String> = if (language == "fr")
        listOf("orion reveille toi", "reveille toi orion", "hey orion")
    else listOf("orion wake up", "wake up orion", "hey orion")

    fun sleepPhrases(language: String): List<String> = if (language == "fr")
        listOf("mets toi en veille", "endors toi", "bonne nuit", "bonne nuit orion", "dors orion")
    else listOf("go to sleep", "sleep orion", "good night", "good night orion")

    fun removeWakePhrase(raw: String, normalizedPhrase: String): String {
        val words = raw.trim().split(Regex("\\s+"))
        var consumed = 0
        var prefix = ""
        while (consumed < words.size && prefix.length <= normalizedPhrase.length) {
            prefix = (prefix + " " + normalize(words[consumed])).trim()
            consumed++
            if (prefix == normalizedPhrase) break
        }
        return words.drop(consumed).joinToString(" ").trim(' ', ',', '.', '!', '?', ':', ';', '-')
    }

    fun isSleepCommand(raw: String, language: String): Boolean {
        val normalized = normalize(raw)
        return sleepPhrases(language).any { normalized == it || normalized == "orion $it" }
    }
}
