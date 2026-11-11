package com.orion.assistant.core

import java.io.File

/** Pont JNI unique et partagé entre l'interface et le service vocal. */
class LlamaCppBridge private constructor() {
    companion object {
        // Chargement différé : un défaut de la bibliothèque native ne doit jamais
        // empêcher l'ouverture du tableau de bord ou les fonctions non locales.
        val available: Boolean by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            try {
                System.loadLibrary("orion_llama")
                true
            } catch (_: Throwable) {
                false
            }
        }
        val shared: LlamaCppBridge by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { LlamaCppBridge() }
        private val runtimeLock = Any()
    }
    private external fun nativeLoad(path: String, contextSize: Int): Boolean
    private external fun nativeGenerate(prompt: String, maxTokens: Int): String
    private external fun nativeUnload()
    private external fun nativeLastError(): String
    private var loadedPath: String? = null
    fun load(path: String, contextSize: Int = 384): Boolean = synchronized(runtimeLock) {
        if (!available) return@synchronized false
        val file = File(path).canonicalFile
        require(file.isFile && file.length() >= 8L) { "Fichier GGUF introuvable ou incomplet." }
        if (loadedPath == file.path) return@synchronized true
        nativeUnload()
        val ok = nativeLoad(file.path, contextSize.coerceIn(320, 384))
        loadedPath = if (ok) file.path else null
        if (!ok) throw IllegalStateException(nativeLastError().ifBlank { "Le chargement GGUF a échoué sans diagnostic natif." })
        true
    }
    fun isLoaded(path: String? = null): Boolean = synchronized(runtimeLock) {
        val current = loadedPath ?: return@synchronized false
        path == null || current == File(path).canonicalPath
    }
    fun generate(prompt: String, maxTokens: Int = 32): String = synchronized(runtimeLock) {
        check(available) { "Bibliothèque native ORION indisponible." }
        check(loadedPath != null) { "Aucun modèle GGUF n'est chargé." }
        val result = nativeGenerate(prompt.take(1800), maxTokens.coerceIn(8, 32))
        if (result.startsWith("ERREUR ORION:")) throw IllegalStateException(result.removePrefix("ERREUR ORION:").trim())
        if (result.isBlank()) throw IllegalStateException("Le moteur local n'a produit aucun texte. Vérifie le modèle GGUF et réessaie.")
        result
    }
    fun unload() = synchronized(runtimeLock) {
        // Ne déclenche pas le chargement JNI uniquement pour vider un modèle inexistant.
        if (loadedPath != null && available) nativeUnload()
        loadedPath = null
    }
}
