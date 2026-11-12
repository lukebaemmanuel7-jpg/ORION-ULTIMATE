package com.orion.assistant.core

import java.io.File

/**
 * Couche d'orchestration propre à ORION.
 *
 * L'interface de l'application ne dépend plus directement de llama.cpp :
 * ce backend est isolé derrière cette façade et pourra être remplacé après
 * validation d'un autre runtime. Les fichiers de poids restent compatibles GGUF.
 */
internal interface OrionInferenceBackend {
    val id: String
    fun isAvailable(): Boolean
    fun isLoaded(path: String? = null): Boolean
    fun load(file: File, contextSize: Int): Boolean
    fun generate(prompt: String, maxTokens: Int): String
    fun unload()
}

class OrionNeuralEngine private constructor() {
    companion object {
        val shared: OrionNeuralEngine by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            OrionNeuralEngine()
        }
    }

    private val lock = Any()
    private val backend: OrionInferenceBackend = LlamaCppBackend()
    @Volatile private var state = "INITIALISATION"
    @Volatile private var activeModel = ""
    @Volatile private var lastOperation = "Aucune"
    @Volatile private var lastDurationMs = 0L
    @Volatile private var lastLoadDurationMs = 0L
    @Volatile private var lastError = ""

    fun isAvailable(): Boolean = backend.isAvailable()

    fun isLoaded(path: String? = null): Boolean = backend.isLoaded(path)

    fun load(model: File, contextSize: Int = 384): Boolean = synchronized(lock) {
        val file = model.canonicalFile
        state = "CHARGEMENT"
        lastOperation = "Chargement du modèle"
        lastError = ""
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            val result = backend.load(file, contextSize)
            activeModel = if (result) file.name else ""
            state = if (result) "PRÊT" else "ÉCHEC CHARGEMENT"
            result
        } catch (error: Exception) {
            activeModel = ""
            state = "ERREUR"
            lastError = error.message ?: error.javaClass.simpleName
            throw error
        } finally {
            lastLoadDurationMs = android.os.SystemClock.elapsedRealtime() - started
            lastDurationMs = lastLoadDurationMs
        }
    }

    fun generate(model: File, prompt: String, maxTokens: Int = 96): String = synchronized(lock) {
        if (!backend.isLoaded(model.absolutePath)) load(model, 384)
        activeModel = model.name
        check(backend.isLoaded(model.absolutePath)) { "Le modèle demandé n'est pas chargé dans le moteur ORION." }
        state = "GÉNÉRATION"
        lastOperation = "Génération locale"
        lastError = ""
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            val answer = backend.generate(prompt, maxTokens)
            state = "PRÊT"
            answer
        } catch (error: Exception) {
            state = "ERREUR GÉNÉRATION"
            lastError = error.message ?: error.javaClass.simpleName
            throw error
        } finally {
            lastDurationMs = android.os.SystemClock.elapsedRealtime() - started
        }
    }

    /** Teste réellement chargement, tokenisation, préremplissage et génération locale. */
    fun selfTest(model: File): String {
        // Test minimal : vérifier l'inférence réelle sans imposer un long préremplissage.
        val prompt = "<|im_start|>user\nDis OK.<|im_end|>\n<|im_start|>assistant\n"
        val answer = generate(model, prompt, 8).trim()
        check(answer.isNotBlank()) { "Le test du moteur local n'a produit aucune réponse." }
        return answer
    }

    fun unload() = synchronized(lock) {
        backend.unload()
        activeModel = ""
        state = "DÉCHARGÉ"
    }

    fun diagnosticSummary(): String {
        val error = lastError.take(180)
        return "architecture=ORION-ENGINE-v1, backend=${backend.id}, état=$state, modèle=${activeModel.ifBlank { "aucun" }}, " +
            "opération=$lastOperation, durée=${lastDurationMs}ms" +
            ", chargement=${lastLoadDurationMs}ms, inférence=${LlamaCppBridge.shared.generationDiagnosticSummary()}" +
            if (error.isNotBlank()) ", erreur=$error" else ""
    }

    private class LlamaCppBackend : OrionInferenceBackend {
        override val id: String = "llama.cpp (backend actuel)"
        override fun isAvailable(): Boolean = LlamaCppBridge.available
        override fun isLoaded(path: String?): Boolean = LlamaCppBridge.shared.isLoaded(path)
        override fun load(file: File, contextSize: Int): Boolean =
            LlamaCppBridge.shared.load(file.absolutePath, contextSize)
        override fun generate(prompt: String, maxTokens: Int): String =
            LlamaCppBridge.shared.generate(prompt, maxTokens)
        override fun unload() = LlamaCppBridge.shared.unload()
    }
}
