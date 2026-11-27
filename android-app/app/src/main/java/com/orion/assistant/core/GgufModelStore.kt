package com.orion.assistant.core

import android.app.ActivityManager
import android.content.Context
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
    private val dir = OrionStorageLayout(context).models.apply { mkdirs() }

    private data class DocumentInfo(val name: String, val size: Long?)

    companion object {
        // Limite volontairement conservatrice pour les téléphones à mémoire limitée.
        private const val MAX_MODEL_BYTES = 1200L * 1024 * 1024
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
            "Modèle trop volumineux : ORION accepte au maximum 1,2 Go sur cette version mobile."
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
                            "Modèle trop volumineux : limite de 1,2 Go dépassée."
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

    fun activeFile(): File? {
        val configured = prefs.getString("active_path", null)?.let(::File)
            ?.takeIf { it.isFile && it.length() >= 8 }
        val target = File(dir, "active-model.gguf")

        // Migration douce des modèles importés par une version antérieure dans filesDir/models.
        // L'original n'est jamais supprimé : si la copie échoue, l'ancien chemin reste utilisable.
        if (configured != null && configured.canonicalFile != target.canonicalFile) {
            if (!target.isFile || target.length() != configured.length()) {
                val temporary = File(dir, "active-model.migration")
                runCatching {
                    temporary.delete()
                    FileInputStream(configured).use { input ->
                        FileOutputStream(temporary, false).use { output ->
                            input.copyTo(output, 1024 * 1024)
                            output.fd.sync()
                        }
                    }
                    require(temporary.length() == configured.length()) { "Copie du modèle incomplète." }
                    require(temporary.renameTo(target)) { "Migration du modèle impossible." }
                    prefs.edit().putString("active_path", target.absolutePath).apply()
                    target
                }.getOrNull()?.let { return it }
            } else {
                prefs.edit().putString("active_path", target.absolutePath).apply()
                return target
            }
            return configured
        }

        if (target.isFile && target.length() >= 8) {
            prefs.edit().putString("active_path", target.absolutePath).apply()
            return target
        }
        return configured
    }

    /** Refuse un chargement si la RAM disponible ne laisse pas de marge au système. */
    fun hasSafeMemoryHeadroom(file: File? = activeFile()): Boolean {
        if (file == null || !file.isFile) return false
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        val estimatedNeed = (file.length() * 1.35).toLong() + 640L * 1024 * 1024
        return memory.availMem > estimatedNeed
    }

    fun clearReference() { prefs.edit().remove("active_path").apply() }
}
