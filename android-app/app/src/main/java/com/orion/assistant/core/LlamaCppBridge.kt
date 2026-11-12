package com.orion.assistant.core

import java.io.File

/** Pont JNI unique et partagé entre l'interface et le service vocal. */
class LlamaCppBridge private constructor() {
    companion object {
        val available: Boolean = try { System.loadLibrary("orion_llama"); true } catch (_: Throwable) { false }
        val shared: LlamaCppBridge by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { LlamaCppBridge() }
        private val runtimeLock = Any()
    }
    private external fun nativeLoad(path: String, contextSize: Int): Boolean
    private external fun nativeGenerate(prompt: String, maxTokens: Int): String
    private external fun nativeUnload()
    private external fun nativeLastError(): String
    private external fun nativeLastGenerationDiagnostic(): String
    @Volatile private var loadedPath: String? = null
    @Volatile private var generationInProgress: Boolean = false
    @Volatile private var lastGenerationDetails: String = "Aucune génération locale effectuée."
    fun generationDiagnosticSummary(): String = lastGenerationDetails
    fun load(path: String, contextSize: Int = 384): Boolean = synchronized(runtimeLock) {
        if (!available) return@synchronized false
        val file = File(path).canonicalFile
        require(file.isFile && file.length() >= 8L) { "Fichier GGUF introuvable ou incomplet." }
        if (loadedPath == file.path) return@synchronized true
        loadedPath = null
        nativeUnload()
        val ok = nativeLoad(file.path, contextSize.coerceIn(384, 512))
        loadedPath = if (ok) file.path else null
        if (!ok) throw IllegalStateException(nativeLastError().ifBlank { "Le chargement GGUF a échoué sans diagnostic natif." })
        true
    }
    /** Non-bloquant : l'interface ne doit jamais attendre le verrou JNI de generate(). */
    fun isLoaded(path: String? = null): Boolean {
        val current = loadedPath ?: return false
        return path == null || current == runCatching { File(path).canonicalPath }.getOrDefault(path)
    }

    fun isGenerating(): Boolean = generationInProgress
    fun generate(prompt: String, maxTokens: Int = 128): String = synchronized(runtimeLock) {
        check(available) { "Bibliothèque native ORION indisponible." }
        check(loadedPath != null) { "Aucun modèle GGUF n'est chargé." }
        generationInProgress = true
        try {
            val startedAt = android.os.SystemClock.elapsedRealtime()
            require(prompt.isNotBlank()) { "Le prompt du moteur local est vide." }
            require(prompt.length <= 1800) { "Prompt trop long pour le moteur local. Réduis le contexte avant la génération." }
            // Ne pas tronquer la fin du prompt : elle contient la question actuelle.
            val result = nativeGenerate(prompt, maxTokens.coerceIn(16, 96))
            lastGenerationDetails = runCatching { nativeLastGenerationDiagnostic() }.getOrDefault("Diagnostic natif indisponible.")
            android.util.Log.i("ORION_ENGINE", "Génération locale terminée en ${android.os.SystemClock.elapsedRealtime() - startedAt} ms : $lastGenerationDetails")
            if (result.startsWith("ERREUR ORION:")) {
                android.util.Log.e("ORION_ENGINE", "Échec d'inférence : $lastGenerationDetails")
                throw IllegalStateException(result.removePrefix("ERREUR ORION:").trim() + " [$lastGenerationDetails]")
            }
            if (result.isBlank()) throw IllegalStateException("Le moteur local n'a produit aucun texte. Vérifie le modèle GGUF et réessaie.")
            result
        } finally {
            generationInProgress = false
        }
    }
    fun unload() = synchronized(runtimeLock) { if (available) nativeUnload(); loadedPath = null }
}
