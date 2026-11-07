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
        var size: Long? = null
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) { name = it.getString(0) ?: name; if (!it.isNull(1)) size = it.getLong(1) }
        }
        require(name.endsWith(".gguf", true)) { "Sélectionne un fichier .gguf." }
        require(dir.usableSpace > (size ?: 0L) + 384L * 1024 * 1024) { "Espace insuffisant : garde au moins 384 Mo libres après import." }
        val temp = File(dir, "model.tmp")
        val target = File(dir, "active-model.gguf")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("Fichier illisible.")
            input.use { src -> FileOutputStream(temp).use { dst -> src.copyTo(dst, 1024 * 1024); dst.fd.sync() } }
            require(temp.length() >= 8L) { "Fichier GGUF incomplet." }
            FileInputStream(temp).use { src ->
                val header = ByteArray(8)
                require(src.read(header) == 8 && String(header, 0, 4, Charsets.US_ASCII) == "GGUF") { "Signature GGUF invalide." }
                val version = (header[4].toInt() and 255) or ((header[5].toInt() and 255) shl 8) or ((header[6].toInt() and 255) shl 16) or ((header[7].toInt() and 255) shl 24)
                require(version in 2..3) { "Version GGUF non prise en charge." }
            }
            if (target.exists()) require(target.delete()) { "Impossible de remplacer l'ancien modèle." }
            require(temp.renameTo(target)) { "Impossible de finaliser l'import." }
            prefs.edit().putString("active_path", target.absolutePath).apply()
            return target
        } catch (e: Exception) { temp.delete(); throw e }
    }
    fun activeFile(): File? = prefs.getString("active_path", null)?.let(::File)?.takeIf { it.isFile && it.length() >= 8L }
    fun clearReference() { prefs.edit().remove("active_path").apply() }
}
