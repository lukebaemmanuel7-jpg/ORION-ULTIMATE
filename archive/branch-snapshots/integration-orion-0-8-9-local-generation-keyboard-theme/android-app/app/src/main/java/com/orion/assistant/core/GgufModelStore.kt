package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** Stockage privé : le modèle est choisi explicitement par l'utilisateur. */
class GgufModelStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("orion_models", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "models").apply { mkdirs() }

    fun import(uri: Uri): File {
        var name = "orion-model.gguf"
        var declaredSize: Long? = null
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                name = cursor.getString(0) ?: name
                if (!cursor.isNull(1)) declaredSize = cursor.getLong(1)
            }
        }
        require(name.endsWith(".gguf", true)) { "Sélectionne un fichier .gguf." }
        require(declaredSize == null || declaredSize!! >= HEADER_SIZE) { "Le fichier GGUF annoncé est trop petit." }
        val maxImportBytes = minOf(MAX_MODEL_BYTES, dir.usableSpace - MIN_FREE_AFTER_IMPORT)
        require(maxImportBytes >= HEADER_SIZE && (declaredSize == null || declaredSize!! <= maxImportBytes)) {
            "Espace insuffisant ou modèle trop volumineux. Garde au moins 384 Mo libres après import."
        }

        val temp = File(dir, "model.importing")
        val target = File(dir, "active-model.gguf")
        val backup = File(dir, "active-model.previous")
        temp.delete()
        backup.delete()

        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("Fichier illisible.")
            var copied = 0L
            input.use { src ->
                FileOutputStream(temp).use { dst ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    while (true) {
                        val count = src.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        copied += count
                        if (copied > maxImportBytes) {
                            error("Le modèle dépasse la taille maximale autorisée ou l'espace disponible.")
                        }
                        if (declaredSize != null && copied > declaredSize!!) {
                            error("Le fichier reçu dépasse la taille annoncée.")
                        }
                        dst.write(buffer, 0, count)
                    }
                    dst.fd.sync()
                }
            }

            require(copied >= HEADER_SIZE) { "Fichier GGUF incomplet." }
            if (declaredSize != null) {
                require(copied == declaredSize) { "Import incomplet : taille reçue différente de la taille annoncée." }
            }
            validateHeader(temp)

            // Garde l'ancien modèle tant que le nouveau n'est pas validé et installé.
            val hadPrevious = target.exists()
            if (hadPrevious) require(target.renameTo(backup)) {
                "Impossible de protéger l'ancien modèle avant le remplacement."
            }
            if (!temp.renameTo(target)) {
                if (hadPrevious) backup.renameTo(target)
                error("Impossible de finaliser l'import du nouveau modèle.")
            }

            val saved = prefs.edit().putString("active_path", target.absolutePath).commit()
            if (!saved) {
                target.delete()
                if (hadPrevious) backup.renameTo(target)
                error("Impossible d'enregistrer le modèle actif.")
            }
            backup.delete()
            return target
        } catch (e: Exception) {
            temp.delete()
            if (backup.exists() && !target.exists()) backup.renameTo(target)
            throw e
        }
    }

    private fun validateHeader(file: File) {
        FileInputStream(file).use { src ->
            val header = ByteArray(HEADER_SIZE.toInt())
            var offset = 0
            while (offset < header.size) {
                val read = src.read(header, offset, header.size - offset)
                if (read < 0) break
                offset += read
            }
            require(offset == header.size && String(header, 0, 4, Charsets.US_ASCII) == "GGUF") {
                "Signature GGUF invalide."
            }
            val version = (header[4].toInt() and 255) or
                ((header[5].toInt() and 255) shl 8) or
                ((header[6].toInt() and 255) shl 16) or
                ((header[7].toInt() and 255) shl 24)
            require(version in 2..3) { "Version GGUF non prise en charge." }
        }
    }

    fun activeFile(): File? = prefs.getString("active_path", null)
        ?.let(::File)
        ?.takeIf { it.isFile && it.length() >= HEADER_SIZE && runCatching { validateHeader(it) }.isSuccess }

    fun clearReference() {
        prefs.edit().remove("active_path").commit()
    }

    private companion object {
        const val HEADER_SIZE = 8L
        const val MIN_FREE_AFTER_IMPORT = 384L * 1024 * 1024
        const val MAX_MODEL_BYTES = 2L * 1024 * 1024 * 1024
        const val COPY_BUFFER_SIZE = 1024 * 1024
    }
}
