package com.orion.assistant

import com.orion.assistant.core.OrionConversationTurn
import com.orion.assistant.core.OrionKnowledgeItem
import com.orion.assistant.core.OrionModelGateway
import com.orion.assistant.core.OrionModelRequest
import com.orion.assistant.core.OrionModelResult
import com.orion.assistant.core.OrionTurnRole
import com.orion.assistant.nativeai.NativeLlamaRuntime
import java.io.File

/**
 * Optional on-device llama.cpp provider. It never downloads models and never
 * contacts a network endpoint. A model must be imported into app-private storage.
 */
class AndroidNativeLlamaModelGateway(
    private val modelFileProvider: () -> File?,
    private val availableRamBytes: () -> Long?,
    private val thermalStatus: () -> Int? = { null },
    private val contextTokens: Int = 768,
    private val threads: Int = 2,
    private val maxOutputTokens: Int = 192
) : OrionModelGateway {
    constructor(
        modelFile: File,
        availableRamBytes: () -> Long?,
        thermalStatus: () -> Int? = { null },
        contextTokens: Int = 768,
        threads: Int = 2,
        maxOutputTokens: Int = 192
    ) : this({ modelFile }, availableRamBytes, thermalStatus, contextTokens, threads, maxOutputTokens)
    private val lock = Any()
    private val runtime = NativeLlamaRuntime()
    private var initialized = false
    private var loadedPath: String? = null

    override fun generate(request: OrionModelRequest): OrionModelResult? = synchronized(lock) {
        if (!isResourceEligible()) {
            unloadLocked()
            return null
        }
        val modelFile = runCatching { modelFileProvider() }.getOrNull() ?: run {
            unloadLocked()
            return null
        }
        if (!modelFile.isFile || !modelFile.canRead()) {
            unloadLocked()
            return null
        }
        val canonicalPath = runCatching { modelFile.canonicalPath }.getOrNull() ?: return null
        if (!ensureLoaded(canonicalPath)) return null

        val systemPrompt = buildString {
            append("Tu es O.R.I.O.N., le majordome numérique personnel. ")
            append("Réponds en français, avec calme, précision et naturel. ")
            append("N'invente aucune information et signale clairement les incertitudes. ")
            append("Comprends le contexte et respecte les limites de tes connaissances. ")
            request.memories.take(3).forEach { append("\n[MÉMOIRE] ").append(bounded(it, 420)) }
            request.knowledge.take(4).forEach { append("\n[CONNAISSANCE] ").append(bounded(it, 500)) }
            append("\nDevise : Comprendre. Anticiper. Analyser. Agir.")
        }
        val history = request.conversation.takeLast(4).joinToString("\n") { turn ->
            val role = if (turn.role == OrionTurnRole.USER) "Utilisateur" else "ORION"
            "$role : ${turn.content.take(500)}"
        }
        val prompt = buildString {
            if (history.isNotBlank()) append("Contexte récent :\n").append(history).append("\n")
            append(request.userMessage.take(1_500))
        }
        val answer = runCatching {
            runtime.nativeGenerate(systemPrompt, prompt, maxOutputTokens)
        }.getOrNull()?.trim()?.take(request.maxOutputCharacters).orEmpty()
        answer.takeIf { it.isNotBlank() }?.let {
            OrionModelResult(it, "Android natif / llama.cpp", modelFile.name)
        }
    }

    private fun ensureLoaded(path: String): Boolean {
        if (loadedPath == path) return true
        unloadLocked()
        return runCatching {
            NativeLlamaRuntime.loadLibrary()
            if (!initialized) {
                runtime.nativeInit()
                initialized = true
            }
            val error = runtime.nativeLoad(path, contextTokens, threads)
            if (error != null) {
                runCatching { runtime.nativeUnload() }
                loadedPath = null
                false
            } else {
                loadedPath = path
                true
            }
        }.getOrDefault(false)
    }

    private fun isResourceEligible(): Boolean {
        val available = runCatching { availableRamBytes() }.getOrNull() ?: return false
        // Leave headroom for Android, the UI, and the encrypted CORE stores.
        if (available < MIN_AVAILABLE_RAM_BYTES) return false
        val thermal = runCatching { thermalStatus() }.getOrNull()
        if (thermal != null && thermal >= THERMAL_STATUS_SEVERE) return false
        return true
    }

    private fun bounded(item: OrionKnowledgeItem, contentLimit: Int): String =
        item.title.take(100) + ": " + item.content.take(contentLimit) +
            (item.source?.let { " (source: ${it.take(180)})" } ?: "")

    private fun unloadLocked() {
        if (loadedPath != null) runCatching { runtime.nativeUnload() }
        loadedPath = null
    }

    fun unload() = synchronized(lock) { unloadLocked() }

    companion object {
        private const val MIN_AVAILABLE_RAM_BYTES = 850L * 1024L * 1024L
        private const val THERMAL_STATUS_SEVERE = 4
    }
}
