package com.orion.assistant.core

import android.content.Context
import android.app.ActivityManager
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Importe un GGUF explicitement choisi vers le stockage privé, sans exposer le chemin externe au moteur. */
class GgufModelStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("orion_models", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "models").apply { mkdirs() }

    private data class DocumentInfo(val name: String, val size: Long?)

    companion object {
        // Limite volontairement conservatrice pour les téléphones à mémoire limitée.
        private const val MAX_MODEL_BYTES = 2L * 1024 * 1024 * 1024
        private const val MIN_FREE_BYTES = 512L * 1024 * 1024
    }

    private fun documentInfo(uri: Uri): DocumentInfo {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0) ?: "orion-model.gguf"
                val size = if (c.isNull(1)) null else c.getLong(1)
                return DocumentInfo(name, size)
            }
        }
        return DocumentInfo(uri.lastPathSegment?.substringAfterLast('/') ?: "orion-model.gguf", null)
    }

    fun import(uri: Uri): File {
        val info = documentInfo(uri)
        val name = info.name.take(180)
        require(name.endsWith(".gguf", ignoreCase = true)) { "Sélectionne un fichier .gguf." }
        val target = File(dir, "active-model.gguf")
        val temp = File(dir, "active-model.tmp")
        require(info.size == null || info.size in 8L..MAX_MODEL_BYTES) {
            "Modèle trop volumineux : ORION accepte au maximum 2 Go sur cette version mobile."
        }
        val requiredSpace = (info.size ?: 0L) + MIN_FREE_BYTES
        require(dir.usableSpace > requiredSpace) {
            "Espace insuffisant pour importer ce modèle en conservant 512 Mo de réserve."
        }
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Impossible de lire le fichier sélectionné." }
                FileOutputStream(temp, false).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var copied = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= MAX_MODEL_BYTES) {
                            "Modèle trop volumineux : limite de 2 Go dépassée."
                        }
                        require(dir.usableSpace > MIN_FREE_BYTES) {
                            "Import interrompu pour préserver au moins 512 Mo d'espace libre."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            require(dir.usableSpace >= MIN_FREE_BYTES) {
                "Import annulé : la réserve minimale de 512 Mo n'a pas pu être préservée."
            }
            require(temp.length() >= 8) { "Fichier GGUF incomplet." }
            FileInputStream(temp).use { input ->
                val header = ByteArray(8)
                require(input.read(header) == 8 && String(header, 0, 4, Charsets.US_ASCII) == "GGUF") {
                    "Signature GGUF invalide."
                }
                val version = (header[4].toInt() and 0xff) or
                    ((header[5].toInt() and 0xff) shl 8) or
                    ((header[6].toInt() and 0xff) shl 16) or
                    ((header[7].toInt() and 0xff) shl 24)
                require(version in 2..3) { "Version GGUF non prise en charge : $version." }
            }
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                // Fallback conservateur : ne publier la référence qu'après copie terminée.
                val replacement = File(dir, "active-model.new")
                val backup = File(dir, "active-model.bak")
                replacement.delete()
                backup.delete()
                FileOutputStream(replacement, false).use { output ->
                    FileInputStream(temp).use { input -> input.copyTo(output, 1024 * 1024) }
                    output.fd.sync()
                }
                if (target.exists() && !target.renameTo(backup)) {
                    throw IllegalStateException("Impossible de protéger l'ancien modèle pendant le remplacement.")
                }
                if (!replacement.renameTo(target)) {
                    if (backup.exists()) backup.renameTo(target)
                    throw IllegalStateException("Impossible de finaliser l'import du modèle.")
                }
                backup.delete()
                temp.delete()
            }
            prefs.edit().putString("active_path", target.absolutePath).apply()
            return target
        } catch (error: Exception) {
            temp.delete()
            throw error
        }
    }

    /** Restaure un modèle portable uniquement si aucun modèle privé actif n'est référencé. */
    @Synchronized
    fun restoreFromVault(vault: OrionDataVault): File? {
        activeFile()?.let { return it }
        val target = File(dir, "active-model.gguf")
        if (!vault.restoreLatestModelTo(target)) return null
        if (!prefs.edit().putString("active_path", target.absolutePath).commit()) {
            target.delete()
            throw IllegalStateException("Impossible d'enregistrer la référence du modèle restauré.")
        }
        return target
    }

    /** Vérifie le budget RAM disponible avant tout chargement natif afin de réduire les OOM. */
    fun modelLoadBlockReason(contextSize: Int = 640): String? {
        val model = activeFile() ?: return "Aucun modèle GGUF actif."
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return "Impossible de mesurer la mémoire disponible."
        val memoryInfo = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memoryInfo)
        val reserve = if (manager.isLowRamDevice) 640L else 512L
        val contextReserve = contextSize.coerceIn(512, 768).toLong() * 1024L * 1024L / 4L
        val estimatedBytes = (model.length().toDouble() * 1.20).toLong() +
            reserve * 1024L * 1024L + contextReserve
        if (memoryInfo.lowMemory || memoryInfo.availMem < estimatedBytes) {
            val availableMb = memoryInfo.availMem / (1024L * 1024L)
            val requiredMb = estimatedBytes / (1024L * 1024L)
            return "Mémoire insuffisante pour charger ce modèle en sécurité : environ $availableMb Mo disponibles, $requiredMb Mo estimés nécessaires. Ferme les applications inutilisées ou choisis un GGUF plus petit."
        }
        return null
    }

    fun activeFile(): File? = prefs.getString("active_path", null)?.let(::File)?.takeIf { it.isFile && it.length() >= 8 }
    fun clearReference() { prefs.edit().remove("active_path").apply() }
}
