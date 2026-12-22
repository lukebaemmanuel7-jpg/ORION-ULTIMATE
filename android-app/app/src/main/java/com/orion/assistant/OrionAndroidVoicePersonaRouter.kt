package com.orion.assistant

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.orion.assistant.core.OrionAgentPersonaCatalog
import java.util.Locale

data class OrionVoiceSelection(
    val agentId: String,
    val installedVoiceName: String?,
    val availableVoices: Int,
    val languageTag: String,
    val speechRate: Float,
    val pitch: Float,
    val distinctInstalledVoice: Boolean
)

/**
 * Maps agent identity to an installed French TTS voice when the device exposes
 * multiple choices, then applies a stable delivery profile. It never downloads
 * voices or claims that a distinct voice exists when Android exposes only one.
 */
class OrionAndroidVoicePersonaRouter(
    private val textToSpeech: TextToSpeech
) {
    private data class Delivery(val rate: Float, val pitch: Float)

    private val personaOrder = OrionAgentPersonaCatalog.all().map { it.id }
    private var speechLocale: Locale = Locale.FRANCE

    fun setLanguage(language: String) {
        speechLocale = if (language == "en") Locale.US else Locale.FRANCE
    }

    private val delivery = mapOf(
        "orion" to Delivery(1.00f, 1.00f),
        "athena" to Delivery(0.94f, 1.02f),
        "hephaestus" to Delivery(1.02f, 0.96f),
        "thoth" to Delivery(0.91f, 0.98f),
        "seshat" to Delivery(0.96f, 1.04f),
        "harmonia" to Delivery(1.04f, 1.00f),
        "bes" to Delivery(1.07f, 1.03f),
        "sophia" to Delivery(0.95f, 1.05f),
        "mnemosyne" to Delivery(0.93f, 0.97f),
        "argus" to Delivery(1.00f, 0.94f),
        "hygieia" to Delivery(0.96f, 0.98f),
        "horus" to Delivery(0.99f, 1.02f),
        "ptah" to Delivery(1.01f, 0.95f),
        "apollo" to Delivery(1.05f, 1.06f),
        "hermes" to Delivery(1.03f, 1.01f),
        "iris" to Delivery(0.98f, 1.07f),
        "maat" to Delivery(0.92f, 1.00f),
        "isis" to Delivery(1.06f, 1.08f),
        "kronos" to Delivery(0.90f, 0.96f),
        "demeter" to Delivery(0.97f, 0.94f),
        "talos" to Delivery(0.99f, 0.92f)
    )

    fun apply(agentId: String): OrionVoiceSelection {
        val catalogId = when (agentId) {
            "memory" -> "mnemosyne"
            "conversation" -> "orion"
            "research" -> "seshat"
            "pedagogy" -> "sophia"
            "watchtower" -> "argus"
            else -> agentId
        }
        val persona = OrionAgentPersonaCatalog.find(catalogId)
        val resolvedId = persona?.id ?: "orion"
        val profile = delivery[resolvedId] ?: Delivery(1.00f, 1.00f)
        textToSpeech.language = speechLocale

        val matchingVoices = textToSpeech.voices.orEmpty()
            .filter { it.locale.language.equals(speechLocale.language, ignoreCase = true) }
            .sortedWith(compareBy<Voice>({ it.locale.country != speechLocale.country }, { it.name }))
        val voiceIndex = personaOrder.indexOf(resolvedId).let { if (it < 0) 0 else it }
        val selected = matchingVoices.getOrNull(voiceIndex % matchingVoices.size.coerceAtLeast(1))
        if (selected != null) textToSpeech.voice = selected

        textToSpeech.setSpeechRate(profile.rate)
        textToSpeech.setPitch(profile.pitch)
        return OrionVoiceSelection(
            agentId = resolvedId,
            installedVoiceName = selected?.name,
            availableVoices = matchingVoices.size,
            languageTag = speechLocale.toLanguageTag(),
            speechRate = profile.rate,
            pitch = profile.pitch,
            distinctInstalledVoice = voiceIndex < matchingVoices.size && selected != null
        )
    }
}
