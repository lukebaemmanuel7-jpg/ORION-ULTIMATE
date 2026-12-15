package com.orion.assistant
import android.app.ActivityManager
import android.content.Context
import com.orion.assistant.core.OrionModelGateway
import com.orion.assistant.core.OrionModelRequest
import com.orion.assistant.core.OrionModelResult
import com.orion.assistant.core.OrionModelMemoryAdmissionPolicy
import java.io.File

/** Native llama.cpp inference; GGUF weights are user-imported into app-private storage. */
class NativeGgufModelGateway(private val context: Context) : OrionModelGateway {
    private val lock = Any()
    private val engine = NativeLlamaEngine()
    private val modelFile = File(File(context.filesDir, "models"), "active.gguf")
    private var loadedPath: String? = null
    private var loadedLength: Long = -1L
    private var loadedModifiedAt: Long = -1L
    @Volatile private var generationDiagnostic: String? = null
    fun lastGenerationDiagnostic(): String? = generationDiagnostic
    fun hasImportedModel(): Boolean = modelFile.isFile &&
        modelFile.length() in MIN_MODEL_BYTES..MAX_MODEL_BYTES
    fun modelDescription(): String = if (hasImportedModel()) modelFile.name + " · " +
        (modelFile.length() / (1024 * 1024)) + " Mo" else "Aucun modèle GGUF importé"

    override fun generate(request: OrionModelRequest): OrionModelResult? = synchronized(lock) {
        if (!NativeLlamaEngine.available) {
            generationDiagnostic = "Bibliothèque native llama.cpp indisponible."
            return null
        }
        if (!hasImportedModel()) {
            generationDiagnostic = "Aucun modèle GGUF valide n'est importé."
            return null
        }
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val currentLength = modelFile.length()
        val requiredMemory = OrionModelMemoryAdmissionPolicy.minimumAvailableBytes(currentLength) ?: return null
        if (memory.availMem < requiredMemory) {
            generationDiagnostic = "RAM insuffisante pour charger ce modèle sans risque."
            return null
        }
        val currentModifiedAt = modelFile.lastModified()
        if (loadedPath != modelFile.absolutePath || loadedLength != currentLength || loadedModifiedAt != currentModifiedAt) {
            engine.nativeUnload()
            if (!engine.nativeLoadModel(modelFile.absolutePath, CONTEXT_SIZE, THREADS)) {
                loadedPath = null
                loadedLength = -1L
                loadedModifiedAt = -1L
                return null
            }
            loadedPath = modelFile.absolutePath
            loadedLength = currentLength
            loadedModifiedAt = currentModifiedAt
        }
        val prompt = buildString {
            append("Tu es ORION, le majordome numérique personnel. Réponds en français par défaut, avec calme et précision. N'invente aucune action ni source.\n")
            request.memories.take(3).forEach { append("[MÉMOIRE] ").append(it.title).append(": ").append(it.content.take(300)).append('\n') }
            request.knowledge.take(3).forEach { append("[CONNAISSANCE] ").append(it.title).append(": ").append(it.content.take(350)).append('\n') }
            request.conversation.takeLast(4).forEach {
                append(if (it.role.name == "USER") "Utilisateur: " else "ORION: ").append(it.content.take(500)).append('\n')
            }
            append("Utilisateur: ").append(request.userMessage.take(1400)).append("\nORION:")
        }
        val answer = runCatching { engine.nativeGenerate(prompt, 192) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }
        if (answer == null) {
            generationDiagnostic = "Génération native interrompue : délai maximal de 90 secondes dépassé ou erreur de décodage."
            return null
        }
        generationDiagnostic = null
        OrionModelResult(answer, "llama.cpp natif · APK", modelFile.nameWithoutExtension)
    }
    fun unload() = synchronized(lock) {
        if (NativeLlamaEngine.available) runCatching { engine.nativeUnload() }
        loadedPath = null
        loadedLength = -1L
        loadedModifiedAt = -1L
    }
    companion object {
        const val CONTEXT_SIZE = 1024
        const val THREADS = 2
        const val MIN_MODEL_BYTES = OrionModelMemoryAdmissionPolicy.MIN_MODEL_BYTES
        const val MAX_MODEL_BYTES = OrionModelMemoryAdmissionPolicy.MAX_MODEL_BYTES
    }
}
