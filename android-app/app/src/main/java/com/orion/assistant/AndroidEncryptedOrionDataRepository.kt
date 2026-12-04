package com.orion.assistant

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.orion.assistant.core.OrionKnowledgeItem
import com.orion.assistant.core.OrionKnowledgeRepository
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keystore-backed encryption for persistent knowledge and conversation history.
 * Legacy TSV files are migrated only after encrypted replacement is durable.
 */
class AndroidEncryptedOrionDataRepository(
    private val knowledgeJournal: File,
    private val historyJournal: File,
    private val legacyKnowledgeJournal: File? = null,
    private val legacyHistoryJournal: File? = null
) : OrionKnowledgeRepository {
    private val lock = Any()
    private val random = SecureRandom()
    private var knowledge = mutableListOf<OrionKnowledgeItem>()
    private var history = mutableListOf<String>()

    init {
        synchronized(lock) { loadFromDiskAndMigrate() }
    }

    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
        synchronized(lock) {
            if (limit <= 0 || query.isBlank()) return@synchronized emptyList()
            val terms = tokens(query).filterNot { it in STOP_WORDS }.toSet()
            if (terms.isEmpty()) return@synchronized emptyList()
            val phrase = normalize(query)
            knowledge.mapIndexedNotNull { index, item ->
                val title = tokens(item.title)
                val body = tokens(item.content)
                val matched = terms.count { it in title || it in body }
                if (matched == 0) null else {
                    val score = terms.count { it in title } * 4 +
                        terms.count { it in body } +
                        (if (normalize(item.title).contains(phrase)) 10 else 0) +
                        (if (normalize(item.content).contains(phrase)) 5 else 0)
                    score to (index to item)
                }
            }.sortedWith(
                compareByDescending<Pair<Int, Pair<Int, OrionKnowledgeItem>>> { it.first }
                    .thenByDescending { it.second.first }
            ).take(limit).map { it.second.second }
        }

    override fun save(item: OrionKnowledgeItem): Boolean = synchronized(lock) {
        val title = item.title.trim()
        val content = item.content.trim()
        val source = item.source?.trim()?.takeIf { it.isNotEmpty() }
        if (title.isEmpty() || content.isEmpty()) return@synchronized false
        if (knowledge.any {
            it.title.equals(title, ignoreCase = true) &&
                it.content.equals(content, ignoreCase = true)
        }) return@synchronized false
        val before = knowledge.toList()
        knowledge += OrionKnowledgeItem(title, content, source)
        try {
            persistKnowledge()
            true
        } catch (failure: Exception) {
            knowledge = before.toMutableList()
            throw failure
        }
    }

    fun listKnowledge(limit: Int = 100): List<OrionKnowledgeItem> =
        synchronized(lock) { if (limit <= 0) emptyList() else knowledge.takeLast(limit) }

    fun clearKnowledge(): Boolean = synchronized(lock) {
        val before = knowledge.toList()
        knowledge.clear()
        try {
            persistKnowledge()
            true
        } catch (_: Exception) {
            knowledge = before.toMutableList()
            false
        }
    }

    fun loadConversationHistory(limit: Int = 200): List<String> =
        synchronized(lock) { if (limit <= 0) emptyList() else history.takeLast(limit) }

    fun saveConversationHistory(entries: List<String>, limit: Int = 200): Boolean =
        synchronized(lock) {
            if (limit <= 0) return@synchronized false
            val before = history.toList()
            history = entries.filter { it.isNotBlank() }.takeLast(limit).toMutableList()
            try {
                persistHistory()
                true
            } catch (_: Exception) {
                history = before.toMutableList()
                false
            }
        }

    fun clearConversationHistory(): Boolean = saveConversationHistory(emptyList())

    /** Reload after an authenticated DATA archive restore. */
    fun reload() = synchronized(lock) { loadFromDiskAndMigrate() }

    private fun loadFromDiskAndMigrate() {
        val encryptedKnowledge = if (knowledgeJournal.isFile) {
            decodeKnowledge(decrypt(knowledgeJournal.readBytes(), KNOWLEDGE_AAD))
        } else emptyList()
        val legacyKnowledge = legacyKnowledgeJournal?.takeIf { it.isFile }?.let { file ->
            decodeLegacyKnowledge(file.readLines(Charsets.UTF_8))
        }.orEmpty()
        knowledge = (encryptedKnowledge + legacyKnowledge)
            .distinctBy { "${it.title.trim().lowercase()}|${it.content.trim().lowercase()}|${it.source.orEmpty().trim().lowercase()}" }
            .toMutableList()
        if (legacyKnowledgeJournal?.isFile == true) {
            backupLegacyJournal(legacyKnowledgeJournal)
            persistKnowledge()
            val verifiedKnowledge = decodeKnowledge(
                decrypt(knowledgeJournal.readBytes(), KNOWLEDGE_AAD)
            )
            check(verifiedKnowledge == knowledge) {
                "Vérification après migration des connaissances échouée ; source conservée."
            }
            check(legacyKnowledgeJournal.delete()) {
                "Connaissances chiffrées et vérifiées, mais l'ancien fichier en clair n'a pas pu être supprimé."
            }
        }

        val encryptedHistory = if (historyJournal.isFile) {
            decodeHistory(decrypt(historyJournal.readBytes(), HISTORY_AAD))
        } else emptyList()
        val legacyHistory = legacyHistoryJournal?.takeIf { it.isFile }?.let { file ->
            decodeLegacyHistory(file.readLines(Charsets.UTF_8))
        }.orEmpty()
        val alreadyIncluded = legacyHistory.isEmpty() ||
            encryptedHistory.takeLast(legacyHistory.size) == legacyHistory
        history = (if (alreadyIncluded) encryptedHistory else encryptedHistory + legacyHistory)
            .takeLast(200).toMutableList()
        if (legacyHistoryJournal?.isFile == true) {
            backupLegacyJournal(legacyHistoryJournal)
            persistHistory()
            val verifiedHistory = decodeHistory(
                decrypt(historyJournal.readBytes(), HISTORY_AAD)
            )
            check(verifiedHistory == history) {
                "Vérification après migration de l'historique échouée ; source conservée."
            }
            check(legacyHistoryJournal.delete()) {
                "Historique chiffré et vérifié, mais l'ancien fichier en clair n'a pas pu être supprimé."
            }
        }
    }

    /**
     * Preserve a byte-for-byte recovery copy before changing a legacy plaintext journal.
     * An existing backup is never overwritten by a later migration attempt.
     */
    private fun backupLegacyJournal(source: File) {
        val backup = File(source.parentFile, source.name + ".pre-encryption.bak")
        if (!backup.exists()) {
            val temporary = File(backup.parentFile, backup.name + ".tmp")
            try {
                FileOutputStream(temporary).use { output ->
                    source.inputStream().use { it.copyTo(output) }
                    output.fd.sync()
                }
                try {
                    Files.move(
                        temporary.toPath(), backup.toPath(),
                        StandardCopyOption.ATOMIC_MOVE
                    )
                } catch (_: Exception) {
                    if (!backup.exists()) Files.move(temporary.toPath(), backup.toPath())
                }
            } finally {
                temporary.delete()
            }
        }
        check(backup.isFile && backup.readBytes().contentEquals(source.readBytes())) {
            "La sauvegarde préalable du journal legacy est absente ou incohérente ; migration interrompue."
        }
    }

    private fun persistKnowledge(values: List<OrionKnowledgeItem> = knowledge) {
        val payload = values.joinToString("\n") { item ->
            listOf(item.title, item.content, item.source.orEmpty()).joinToString("\t") { encode(it) }
        }
        writeEncrypted(knowledgeJournal, payload.toByteArray(StandardCharsets.UTF_8), KNOWLEDGE_AAD)
    }

    private fun persistHistory(values: List<String> = history) {
        val payload = values.joinToString("\n") { encode(it) }
        writeEncrypted(historyJournal, payload.toByteArray(StandardCharsets.UTF_8), HISTORY_AAD)
    }

    private fun decodeKnowledge(plain: String): MutableList<OrionKnowledgeItem> =
        plain.lineSequence().filter { it.isNotBlank() }.map { line ->
            val fields = line.split('\t')
            require(fields.size == 3) { "Journal de connaissances chiffré malformé." }
            OrionKnowledgeItem(
                title = decode(fields[0]),
                content = decode(fields[1]),
                source = decode(fields[2]).ifBlank { null }
            ).also {
                require(it.title.isNotBlank() && it.content.isNotBlank()) {
                    "Entrée de connaissance chiffrée invalide."
                }
            }
        }.toMutableList()

    private fun decodeHistory(plain: String): MutableList<String> =
        plain.lineSequence().filter { it.isNotBlank() }.map { line ->
            decode(line).also { require(it.isNotBlank()) { "Entrée d'historique chiffrée vide." } }
        }.toMutableList()

    private fun decodeLegacyKnowledge(lines: List<String>): MutableList<OrionKnowledgeItem> =
        lines.filter { it.isNotBlank() }.map { line ->
            val fields = line.split('\t')
            require(fields.size == 4) { "Ancien journal de connaissances malformé." }
            OrionKnowledgeItem(
                title = decode(fields[1]),
                content = decode(fields[2]),
                source = decode(fields[3]).ifBlank { null }
            ).also {
                require(it.title.isNotBlank() && it.content.isNotBlank()) {
                    "Ancienne entrée de connaissance invalide."
                }
            }
        }.toMutableList()

    private fun decodeLegacyHistory(lines: List<String>): MutableList<String> =
        lines.filter { it.isNotBlank() }.map { line ->
            decode(line).also { require(it.isNotBlank()) { "Ancienne entrée d'historique vide." } }
        }.toMutableList()

    private fun writeEncrypted(file: File, plain: ByteArray, aad: ByteArray) {
        val parent = file.parentFile ?: error("Répertoire DATA chiffré absent.")
        require(parent.mkdirs() || parent.isDirectory) { "Impossible de créer le répertoire DATA." }
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        val sealed = cipher.doFinal(plain)
        val envelope = ByteBuffer.allocate(MAGIC.size + nonce.size + sealed.size)
            .put(MAGIC).put(nonce).put(sealed).array()
        val temporary = File(parent, file.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(envelope)
                output.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(), file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                Files.move(
                    temporary.toPath(), file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            temporary.delete()
        }
    }

    private fun decrypt(envelope: ByteArray, aad: ByteArray): String {
        require(envelope.size >= MAGIC.size + NONCE_BYTES + TAG_BYTES) {
            "Journal DATA chiffré tronqué."
        }
        val buffer = ByteBuffer.wrap(envelope)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        require(magic.contentEquals(MAGIC)) { "Format de journal DATA inconnu." }
        val nonce = ByteArray(NONCE_BYTES).also(buffer::get)
        val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim().replace(Regex("\\s+"), " ")

    private fun tokens(value: String): Set<String> =
        normalize(value).split(' ').filter { it.length >= 2 }.toSet()

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decode(value: String): String =
        String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "orion_data_aes_gcm_v1"
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
        const val TAG_BYTES = TAG_BITS / 8
        val MAGIC = "ORIONDATA1".toByteArray(StandardCharsets.US_ASCII)
        val KNOWLEDGE_AAD = "ORION-DATA-KNOWLEDGE-v1".toByteArray(StandardCharsets.UTF_8)
        val HISTORY_AAD = "ORION-DATA-HISTORY-v1".toByteArray(StandardCharsets.UTF_8)
        val STOP_WORDS = setOf(
            "a", "au", "aux", "avec", "ce", "ces", "dans", "de", "des", "du",
            "elle", "en", "et", "eux", "il", "ils", "je", "la", "le", "les",
            "leur", "lui", "ma", "mais", "me", "mes", "moi", "mon", "ne", "nos",
            "notre", "nous", "on", "ou", "par", "pas", "pour", "que", "qui",
            "sa", "se", "ses", "son", "sur", "ta", "te", "tes", "toi", "ton",
            "tu", "un", "une", "vos", "votre", "vous", "y"
        )
    }
}
