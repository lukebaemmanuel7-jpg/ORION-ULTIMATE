package com.orion.assistant.core

import android.content.Context
import java.io.File

/**
 * Inventaire des modèles locaux. Ne prétend pas exécuter GGUF :
 * le runtime llama.cpp doit être branché et validé séparément.
 */
class OrionModelManager(context: Context) {
    private val modelsDir = OrionStorageLayout(context).models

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
