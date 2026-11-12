package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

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


    /**
     * Télécharge, vérifie et installe le modèle Qwen compact publié par son éditeur
     * sur Hugging Face. Le téléchargement n'est lancé qu'après action explicite
     * de l'utilisateur depuis les réglages du moteur local.
     */
    fun downloadRecommended(onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val url = java.net.URL(RECOMMENDED_MODEL_URL)
        val connection = (url.openConnection() as? javax.net.ssl.HttpsURLConnection)
            ?: error("Le téléchargement du modèle doit utiliser HTTPS.")
        connection.connectTimeout = 25_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "ORION-ULTIMATE-Android")
        val temp = File(dir, "recommended-model.importing")
        val target = File(dir, "active-model.gguf")
        val backup = File(dir, "active-model.previous")
        temp.delete()
        backup.delete()
        try {
            val code = connection.responseCode
            require(code == 200 && connection.url.protocol.equals("https", true)) {
                "Le serveur du modèle a refusé le téléchargement (HTTP $code)."
            }
            val total = connection.contentLengthLong
            require(total in MIN_RECOMMENDED_BYTES..MAX_RECOMMENDED_BYTES) {
                "Taille du modèle inattendue. Le téléchargement a été interrompu par sécurité."
            }
            val maxAllowed = minOf(MAX_MODEL_BYTES, dir.usableSpace - MIN_FREE_AFTER_IMPORT)
            require(total <= maxAllowed) {
                "Espace insuffisant. Libère de l'espace avant de télécharger le modèle (environ 491 Mo)."
            }
            val digest = MessageDigest.getInstance("SHA-256")
            connection.inputStream.use { src ->
                FileOutputStream(temp).use { dst ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    var copied = 0L
                    while (true) {
                        val count = src.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        copied += count
                        require(copied <= total && copied <= maxAllowed) {
                            "Le fichier téléchargé dépasse la taille annoncée."
                        }
                        digest.update(buffer, 0, count)
                        dst.write(buffer, 0, count)
                        onProgress(copied, total)
                    }
                    dst.fd.sync()
                    require(copied == total) {
                        "Téléchargement incomplet : $copied octets reçus sur $total."
                    }
                }
            }
            val actualSha256 = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
            require(actualSha256.equals(RECOMMENDED_MODEL_SHA256, ignoreCase = true)) {
                "Vérification SHA-256 échouée : le modèle téléchargé ne correspond pas à l'empreinte officielle."
            }
            validateHeader(temp)
            require(temp.length() >= MIN_RECOMMENDED_BYTES) {
                "Le fichier reçu ne ressemble pas au modèle GGUF attendu."
            }
            val hadPrevious = target.exists()
            if (hadPrevious) require(target.renameTo(backup)) {
                "Impossible de protéger le modèle précédent."
            }
            if (!temp.renameTo(target)) {
                if (hadPrevious) backup.renameTo(target)
                error("Impossible d'installer le modèle téléchargé.")
            }
            if (!prefs.edit().putString("active_path", target.absolutePath).commit()) {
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
        } finally {
            connection.disconnect()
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
        const val MIN_RECOMMENDED_BYTES = 300L * 1024 * 1024
        const val MAX_RECOMMENDED_BYTES = 1024L * 1024 * 1024
        const val RECOMMENDED_MODEL_URL = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/6dd44a1/qwen2.5-0.5b-instruct-q4_k_m.gguf"
        const val RECOMMENDED_MODEL_SHA256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
    }
}
