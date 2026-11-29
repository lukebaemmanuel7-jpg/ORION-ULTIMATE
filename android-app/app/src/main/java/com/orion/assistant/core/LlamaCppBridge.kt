package com.orion.assistant.core

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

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
    private var loadedSha256: String? = null

    fun load(path: String, contextSize: Int = 768, expectedSha256: String? = null): Boolean = synchronized(runtimeLock) {
        if (!available) return@synchronized false
        require(path.isNotBlank()) { "Chemin du modèle vide." }
        val file = File(path).canonicalFile
        require(file.isFile && file.length() >= 8L) { "Fichier GGUF introuvable ou incomplet." }
        val length = file.length()
        val modified = file.lastModified()
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        }
        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        if (expectedSha256 != null && !sha256.equals(expectedSha256, ignoreCase = true)) {
            unloadLocked()
            throw IllegalStateException("Intégrité du modèle compromise : SHA-256 différent de celui enregistré à l'import.")
        }
        if (loadedPath == file.path && loadedLength == length && loadedModified == modified && loadedSha256 == sha256) return@synchronized true
        loadedPath = null
        loadedLength = -1L
        loadedModified = -1L
        loadedSha256 = null
        val ok = nativeLoad(file.path, contextSize.coerceIn(512, 1024))
        if (ok) {
            loadedPath = file.path
            loadedLength = length
            loadedModified = modified
            loadedSha256 = sha256
        }
        ok
    }

    /** Charge automatiquement le modèle importé, y compris lorsque la demande vient de la voix. */
    fun ensureLoaded(store: GgufModelStore, contextSize: Int = 768): Boolean {
        val file = store.activeFile() ?: return false
        return load(file.absolutePath, contextSize, store.activeSha256())
    }

    fun isLoaded(): Boolean = synchronized(runtimeLock) { loadedPath != null }

    fun isLoadedFrom(file: File, expectedSha256: String? = null): Boolean = synchronized(runtimeLock) {
        runCatching {
            val canonical = file.canonicalFile
            loadedPath == canonical.path &&
                loadedLength == canonical.length() &&
                loadedModified == canonical.lastModified() &&
                (expectedSha256 == null || loadedSha256.equals(expectedSha256, ignoreCase = true))
        }.getOrDefault(false)
    }

    fun generate(prompt: String, maxTokens: Int = 128): String = synchronized(runtimeLock) {
        check(available) { "Bibliothèque native ORION indisponible." }
        require(prompt.isNotBlank()) { "Le prompt est vide." }
        check(loadedPath != null) { "Aucun modèle GGUF n'est chargé. Charge un modèle dans Intelligence." }
        nativeGenerate(prompt.take(4500), maxTokens.coerceIn(16, 160))
            .ifBlank { "Je n'ai pas pu produire de réponse." }
    }

    private fun unloadLocked() {
        if (available) nativeUnload()
        loadedPath = null
        loadedLength = -1L
        loadedModified = -1L
        loadedSha256 = null
    }

    fun unload() = synchronized(runtimeLock) { unloadLocked() }
}
