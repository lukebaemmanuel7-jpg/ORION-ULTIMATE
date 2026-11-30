package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Importe un GGUF explicitement choisi vers le stockage privé, sans exposer le chemin externe au moteur. */
class GgufModelStore(
    private val context: Context,
    private val beforeActiveModelReplacement: () -> Unit = {}
) {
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

    @Synchronized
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
                        require(dir.usableSpace - count.toLong() >= MIN_FREE_BYTES) {
                            "Import interrompu pour préserver au moins 512 Mo d'espace libre."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                    if (info.size != null) {
                        require(copied == info.size) {
                            "Import incomplet : taille reçue (${copied} octets) différente de la taille annoncée (${info.size} octets)."
                        }
                    }
                }
                val sha256 = FileSha256.of(temp)
                check(prefs.edit().putString("pending_sha256", sha256).commit()) {
                    "Impossible d'enregistrer l'empreinte temporaire du modèle."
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
            // llama.cpp peut conserver le fichier en mémoire mappée. Le décharger avant
            // de remplacer le chemin actif évite de garder un ancien inode chargé.
            if (target.exists()) beforeActiveModelReplacement()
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
            val sha256 = prefs.getString("pending_sha256", null) ?: throw IllegalStateException("SHA-256 absent.")
            check(
                prefs.edit()
                    .putString("active_path", target.absolutePath)
                    .putString("active_sha256", sha256)
                    .remove("pending_sha256")
                    .commit()
            ) { "Le modèle a été copié, mais sa référence sécurisée n'a pas pu être enregistrée." }
            return target
        } catch (error: Exception) {
            temp.delete()
            prefs.edit().remove("pending_sha256").apply()
            throw error
        }
    }

    /**
     * Active une copie immuable de la bibliothèque dans le slot historique llama.cpp.
     * Le fichier source de la bibliothèque n'est jamais déplacé ni supprimé.
     */
    @Synchronized
    fun activateLibraryModel(libraryFile: File): File {
        val libraryRoot = File(dir, "library").canonicalFile
        val source = libraryFile.canonicalFile
        require(source.parentFile == libraryRoot && source.isFile &&
            source.name.matches(Regex("[a-fA-F0-9]{64}\\.gguf"))) {
            "Le modèle doit provenir de la bibliothèque privée ORION."
        }
        require(source.length() in 8L..MAX_MODEL_BYTES) { "Taille de modèle invalide." }
        val checksum = FileSha256.of(source)
        require(source.name.equals("$checksum.gguf", ignoreCase = true)) {
            "Le nom adressé par contenu ne correspond plus à l'empreinte du modèle."
        }
        require(dir.usableSpace > source.length() + MIN_FREE_BYTES) {
            "Espace insuffisant pour activer ce modèle en conservant la réserve de 512 Mo."
        }

        val temp = File(dir, "active-model.activate.tmp")
        val target = File(dir, "active-model.gguf")
        try {
            FileOutputStream(temp, false).use { output ->
                FileInputStream(source).use { input -> input.copyTo(output, 1024 * 1024) }
                output.fd.sync()
            }
            require(temp.length() == source.length() && FileSha256.of(temp) == checksum) {
                "La copie du modèle n'a pas passé la vérification SHA-256."
            }
            FileInputStream(temp).use { input ->
                val header = ByteArray(8)
                require(input.read(header) == 8 && String(header, 0, 4, Charsets.US_ASCII) == "GGUF")
                val version = (header[4].toInt() and 0xff) or
                    ((header[5].toInt() and 0xff) shl 8) or
                    ((header[6].toInt() and 0xff) shl 16) or
                    ((header[7].toInt() and 0xff) shl 24)
                require(version in 2..3) { "Version GGUF non prise en charge." }
            }
            if (target.exists()) beforeActiveModelReplacement()
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                val replacement = File(dir, "active-model.activate.new")
                val backup = File(dir, "active-model.activate.bak")
                replacement.delete()
                backup.delete()
                FileOutputStream(replacement, false).use { output ->
                    FileInputStream(temp).use { it.copyTo(output, 1024 * 1024) }
                    output.fd.sync()
                }
                if (target.exists() && !target.renameTo(backup)) {
                    throw IllegalStateException("Impossible de protéger le modèle actif actuel.")
                }
                if (!replacement.renameTo(target)) {
                    if (backup.exists()) backup.renameTo(target)
                    throw IllegalStateException("Impossible d'activer le modèle sélectionné.")
                }
                backup.delete()
                temp.delete()
            }
            check(prefs.edit()
                .putString("active_path", target.absolutePath)
                .putString("active_sha256", checksum)
                .remove("pending_sha256")
                .commit()) { "Le modèle a été copié, mais sa référence active n'a pas été enregistrée." }
            return target
        } catch (error: Exception) {
            temp.delete()
            throw error
        }
    }

    /**
     * Inventorie les GGUF présents dans le répertoire privé ORION.
     * Le scan est en lecture seule et recalcule les empreintes; il ne charge aucun modèle.
     */
    fun scanInstalledModels(architecture: String): LocalModelInventory.ScanResult =
        LocalModelInventory.scan(dir, architecture)

    /**
     * Retourne uniquement le fichier actif attendu dans le répertoire privé ORION.
     * Une ancienne préférence ou un chemin altéré ne peut pas faire charger un fichier arbitraire.
     */
    fun activeFile(): File? = runCatching {
        val stored = prefs.getString("active_path", null) ?: return null
        val file = File(stored).canonicalFile
        val expected = File(dir, "active-model.gguf").canonicalFile
        file.takeIf { it == expected && it.isFile && it.length() in 8L..MAX_MODEL_BYTES }
    }.getOrNull()

    /**
     * Migration sûre des anciens imports sans empreinte : valide l'en-tête GGUF,
     * calcule SHA-256 en flux et persiste l'empreinte avant toute exécution native.
     * Aucun modèle n'est chargé si le fichier ou les métadonnées sont incohérents.
     */
    @Synchronized
    fun activeSha256(): String? {
        val file = activeFile() ?: return null
        val stored = prefs.getString("active_sha256", null)
        if (stored != null && stored.matches(Regex("[a-fA-F0-9]{64}"))) return stored.lowercase()

        val version = runCatching {
            FileInputStream(file).use { input ->
                val header = ByteArray(8)
                require(input.read(header) == 8 && String(header, 0, 4, Charsets.US_ASCII) == "GGUF")
                (header[4].toInt() and 0xff) or
                    ((header[5].toInt() and 0xff) shl 8) or
                    ((header[6].toInt() and 0xff) shl 16) or
                    ((header[7].toInt() and 0xff) shl 24)
            }
        }.getOrNull() ?: return null
        if (version !in 2..3) return null

        val calculated = runCatching { FileSha256.of(file) }.getOrNull() ?: return null
        val committed = prefs.edit().putString("active_sha256", calculated).commit()
        return calculated.takeIf { committed }
    }

    fun clearReference() {
        prefs.edit().remove("active_path").remove("active_sha256").remove("pending_sha256").commit()
    }
}
