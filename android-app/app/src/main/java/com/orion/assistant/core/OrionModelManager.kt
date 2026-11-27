package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/**
 * Inventaire des modèles locaux. Ne prétend pas exécuter GGUF :
 * le runtime llama.cpp doit être branché et validé séparément.
 */
class OrionModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val modelsDir = OrionStorageLayout(appContext).models

    data class ModelProfile(
        val id: String,
        val displayName: String,
        val fileName: String,
        val recommendedMaxRamMb: Int,
        val purpose: String
    )

    val profiles = listOf(
        ModelProfile("qwen-0.5b", "Qwen 0.5B quantifié", "qwen2.5-0.5b-instruct-q4_k_m.gguf", 1400, "Conversation légère"),
        ModelProfile("general-1b", "Modèle général 1B", "orion-general-1b.gguf", 1900, "Conversation générale"),
        ModelProfile("custom", "Modèle personnalisé", "", 1800, "Modèle fourni par l'utilisateur")
    )

    fun directory(): File = modelsDir

    /** Copie un modèle GGUF choisi explicitement par l'utilisateur dans le stockage privé ORION. */
    fun importModel(uri: Uri): File? = runCatching {
        val name = contextResolverName(uri) ?: "orion-model-${System.currentTimeMillis()}.gguf"
        require(name.lowercase().endsWith(".gguf")) { "Le fichier doit être au format .gguf." }
        val safeName = name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").take(120)
        val target = File(modelsDir, safeName)
        val temp = File(modelsDir, "$safeName.importing")
        val input = appContext.contentResolver.openInputStream(uri) ?: error("Fichier inaccessible.")
        input.use { source -> temp.outputStream().use { sink -> source.copyTo(sink) } }
        require(temp.length() > 0L) { "Le modèle est vide." }
        if (target.exists() && !target.delete()) error("Impossible de remplacer le modèle existant.")
        if (!temp.renameTo(target)) error("Impossible de finaliser l'importation du modèle.")
        target
    }.getOrNull()

    fun installedModels(): List<File> = modelsDir.listFiles()
        ?.filter { it.isFile && it.extension.equals("gguf", true) }
        ?.sortedBy { it.name.lowercase() } ?: emptyList()

    private fun contextResolverName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    fun fileFor(profile: ModelProfile): File? =
        profile.fileName.takeIf { it.isNotBlank() }?.let { File(modelsDir, it) }

    fun isAvailable(profile: ModelProfile): Boolean =
        fileFor(profile)?.let { it.isFile && it.length() > 0L } ?: false

    /** Choisit le modèle le plus ambitieux compatible avec la RAM actuellement disponible. */
    fun chooseForDevice(availableRamMb: Int): ModelProfile =
        profiles.filter { it.id != "custom" && it.recommendedMaxRamMb <= availableRamMb }
            .maxByOrNull { it.recommendedMaxRamMb }
            ?: profiles.first()
}
