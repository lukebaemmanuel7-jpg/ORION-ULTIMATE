package com.orion.assistant.core

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local Android TTS adapter. It never records microphone input or uploads text.
 * Availability is false until Android finishes initializing a French-capable engine.
 */
class AndroidOrionTtsOutput(context: Context) : AutoCloseable {
    private val ready = AtomicBoolean(false)
    @Volatile private var engine: TextToSpeech? = null

    init {
        engine = TextToSpeech(context.applicationContext) { status ->
            val current = engine
            if (status == TextToSpeech.SUCCESS && current != null) {
                val language = current.setLanguage(Locale.FRENCH)
                ready.set(language != TextToSpeech.LANG_MISSING_DATA &&
                    language != TextToSpeech.LANG_NOT_SUPPORTED)
            } else {
                ready.set(false)
            }
        }
    }

    val isReady: Boolean get() = ready.get()

    @Synchronized
    fun speak(text: String): Boolean {
        val clean = text.trim().takeIf { it.isNotEmpty() && it.length <= 2500 } ?: return false
        if (!ready.get()) return false
        return runCatching {
            engine?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "orion_skill_tts") == TextToSpeech.SUCCESS
        }.getOrDefault(false)
    }

    @Synchronized
    override fun close() {
        ready.set(false)
        engine?.stop()
        engine?.shutdown()
        engine = null
    }
}
