package com.orion.assistant.core

import java.io.File

/** Pont JNI unique et partagé entre l'interface et le service vocal. */
class LlamaCppBridge private constructor() {
    companion object {
        val available: Boolean = try {
            System.loadLibrary("orion_llama")
            true
        } catch (_: Throwable) { false }

        /** Une seule instance évite que l'interface et VoiceService gèrent des états divergents. */
        val shared: LlamaCppBridge by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { LlamaCppBridge() }
        private val runtimeLock = Any()
    }

    private external fun nativeLoad(path: String, contextSize: Int): Boolean
    private external fun nativeGenerate(prompt: String, maxTokens: Int): String
    private external fun nativeUnload()

    private var loadedPath: String? = null
    private var loadedLength: Long = -1L
    private var loadedModified: Long = -1L

    fun load(path: String, contextSize: Int = 768): Boolean = synchronized(runtimeLock) {
        if (!available) return@synchronized false
        require(path.isNotBlank()) { "Chemin du modèle vide." }
        val file = File(path).canonicalFile
        require(file.isFile && file.length() >= 8L) { "Fichier GGUF introuvable ou incomplet." }
        val length = file.length()
        val modified = file.lastModified()
        if (loadedPath == file.path && loadedLength == length && loadedModified == modified) return@synchronized true
        loadedPath = null
        loadedLength = -1L
        loadedModified = -1L
        val ok = nativeLoad(file.path, contextSize.coerceIn(512, 1024))
        if (ok) {
            loadedPath = file.path
            loadedLength = length
            loadedModified = modified
        }
        ok
    }

    /** Charge automatiquement le modèle importé, y compris lorsque la demande vient de la voix. */
    fun ensureLoaded(store: GgufModelStore, contextSize: Int = 768): Boolean {
        val file = store.activeFile() ?: return false
        return load(file.absolutePath, contextSize)
    }

    fun isLoaded(): Boolean = synchronized(runtimeLock) { loadedPath != null }

    fun isLoadedFrom(file: File): Boolean = synchronized(runtimeLock) {
        runCatching {
            val canonical = file.canonicalFile
            loadedPath == canonical.path &&
                loadedLength == canonical.length() &&
                loadedModified == canonical.lastModified()
        }.getOrDefault(false)
    }

    fun generate(prompt: String, maxTokens: Int = 128): String = synchronized(runtimeLock) {
        check(available) { "Bibliothèque native ORION indisponible." }
        require(prompt.isNotBlank()) { "Le prompt est vide." }
        check(loadedPath != null) { "Aucun modèle GGUF n'est chargé. Charge un modèle dans Intelligence." }
        nativeGenerate(prompt.take(4500), maxTokens.coerceIn(16, 160))
            .ifBlank { "Je n'ai pas pu produire de réponse." }
    }

    fun unload() = synchronized(runtimeLock) {
        if (available) nativeUnload()
        loadedPath = null
        loadedLength = -1L
        loadedModified = -1L
    }
}
