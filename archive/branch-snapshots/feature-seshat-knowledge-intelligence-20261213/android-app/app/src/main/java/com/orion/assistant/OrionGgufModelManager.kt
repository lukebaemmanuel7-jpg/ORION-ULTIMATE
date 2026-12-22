package com.orion.assistant

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Imports validated GGUF files into app-private storage. */
class OrionGgufModelManager(
    private val modelDirectory: File,
    private val maxModelBytes: Long = DEFAULT_MAX_MODEL_BYTES
) {
    data class Model(val id: String, val displayName: String, val file: File,
                     val sizeBytes: Long, val sha256: String, val ggufVersion: Int)

    fun importModel(input: InputStream, suggestedName: String): Model {
        require(maxModelBytes >= HEADER_BYTES) { "La limite de taille configurée est trop basse." }
        require(modelDirectory.mkdirs() || modelDirectory.isDirectory) {
            "Impossible de créer le dossier privé des modèles."
        }
        val temporary = File.createTempFile(".orion-import-", ".part", modelDirectory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            FileOutputStream(temporary).use { output ->
                input.use { source ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        require(copied <= maxModelBytes - count.toLong()) {
                            "Modèle trop volumineux : limite de $maxModelBytes octets."
                        }
                        require(modelDirectory.usableSpace >= count.toLong()) {
                            "Espace de stockage insuffisant pour importer ce modèle."
                        }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        copied += count
                    }
                }
                output.fd.sync()
            }
            val header = readAndValidateHeader(temporary)
            val hash = digest.digest().toHex()
            val displayName = sanitizeDisplayName(suggestedName)
            val target = File(modelDirectory, "${displayName.take(MAX_NAME_LENGTH)}-${hash.take(12)}.gguf")
            if (target.exists()) {
                temporary.delete()
                return modelFrom(target, displayName)
            }
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (failure: AtomicMoveNotSupportedException) {
                throw IllegalStateException("Le stockage ne permet pas un remplacement atomique du modèle.", failure)
            }
            return Model(hash, displayName, target, target.length(), hash, header.version)
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    /**
     * Resolves an already-imported model without re-hashing multi-gigabyte files
     * on every inference request. The ID must be the full SHA-256 recorded at import.
     */
    fun fileForModelId(id: String?): File? {
        if (id == null || !id.matches(Regex("[a-fA-F0-9]{64}"))) return null
        if (!modelDirectory.isDirectory) return null
        return modelDirectory.listFiles().orEmpty().firstOrNull {
            it.isFile && it.name.endsWith("-${id.take(12)}.gguf", ignoreCase = true)
        }
    }

    /** Returns only valid GGUF files; invalid or interrupted files are ignored. */
    fun listModels(): List<Model> {
        if (!modelDirectory.isDirectory) return emptyList()
        return modelDirectory.listFiles().orEmpty().asSequence()
            .filter { it.isFile && it.extension.equals("gguf", ignoreCase = true) }
            .mapNotNull { file -> runCatching { modelFrom(file, file.nameWithoutExtension) }.getOrNull() }
            .sortedBy { it.displayName.lowercase() }.toList()
    }

    private fun modelFrom(file: File, displayName: String): Model {
        val header = readAndValidateHeader(file)
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        val hash = digest.digest().toHex()
        return Model(hash, displayName, file, file.length(), hash, header.version)
    }

    private data class Header(val version: Int)

    private fun readAndValidateHeader(file: File): Header {
        require(file.isFile && file.length() >= HEADER_BYTES) { "Fichier GGUF incomplet." }
        require(file.length() <= maxModelBytes) { "Fichier GGUF supérieur à la limite autorisée." }
        val bytes = ByteArray(HEADER_BYTES.toInt())
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < bytes.size) {
                val count = input.read(bytes, offset, bytes.size - offset)
                require(count > 0) { "En-tête GGUF tronqué." }
                offset += count
            }
        }
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(4).also(header::get)
        require(magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) { "Signature GGUF invalide." }
        val version = header.int
        require(version == 2 || version == 3) { "Version GGUF non prise en charge : $version." }
        val tensorCount = header.long
        val metadataCount = header.long
        require(tensorCount in 1..MAX_TENSOR_COUNT) { "Nombre de tenseurs GGUF invalide." }
        require(metadataCount in 0..MAX_METADATA_COUNT) { "Métadonnées GGUF invalides." }
        return Header(version)
    }

    private fun sanitizeDisplayName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .substringBeforeLast('.', raw).trim()
            .replace(Regex("[^A-Za-z0-9._-]+"), "-")
            .trim('.', '-', '_').take(MAX_NAME_LENGTH)
        return base.ifBlank { "orion-model" }
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        const val DEFAULT_MAX_MODEL_BYTES = 3L * 1024L * 1024L * 1024L
        private const val HEADER_BYTES = 24L
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val MAX_NAME_LENGTH = 48
        private const val MAX_TENSOR_COUNT = 10_000_000L
        private const val MAX_METADATA_COUNT = 1_000_000L
    }
}
