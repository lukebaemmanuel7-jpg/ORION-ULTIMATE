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
 * Legacy TSV files remain untouched until an explicit migration and purge approval.
 */
private object AndroidOrionDataRepositoryLock { val lock = Any() }

class AndroidEncryptedOrionDataRepository(
    private val knowledgeJournal: File,
    private val historyJournal: File,
    private val legacyKnowledgeJournal: File? = null,
    private val legacyHistoryJournal: File? = null,
    private val conversationMemoryEnabled: Boolean = false,
    private val knowledgeAutoSaveEnabled: Boolean = false
) : OrionKnowledgeRepository {
    private val lock = AndroidOrionDataRepositoryLock.lock
    private val random = SecureRandom()
    private var knowledge = mutableListOf<OrionKnowledgeItem>()
    private var conversations = linkedMapOf<String, MutableList<String>>()

    private var history: MutableList<String>
        get() = conversations.getOrPut(DEFAULT_CONVERSATION_ID) { mutableListOf() }
        set(value) { conversations[DEFAULT_CONVERSATION_ID] = value }

    init {
        synchronized(lock) { loadFromDisk() }
    }

    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
        synchronized(lock) {
            loadFromDisk()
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

    override fun save(item: OrionKnowledgeItem): Boolean =
        knowledgeAutoSaveEnabled && saveInternal(item)

    fun saveExplicitly(item: OrionKnowledgeItem, explicitlyApproved: Boolean): Boolean =
        explicitlyApproved && saveInternal(item)

    private fun saveInternal(item: OrionKnowledgeItem): Boolean = synchronized(lock) {
        loadFromDisk()
        val title = item.title.trim()
        val content = item.content.trim()
        val source = item.source?.trim()?.takeIf { it.isNotEmpty() }
        if (title.isEmpty() || content.isEmpty()) return@synchronized false
        if (title.length > MAX_KNOWLEDGE_TITLE_CHARS || content.length > MAX_KNOWLEDGE_CONTENT_CHARS || (source?.length ?: 0) > MAX_KNOWLEDGE_SOURCE_CHARS || knowledge.size >= MAX_KNOWLEDGE_ITEMS) return@synchronized false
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
        synchronized(lock) {
            loadFromDisk()
            if (limit <= 0) emptyList() else knowledge.takeLast(limit)
        }

    fun clearKnowledge(): Boolean = synchronized(lock) {
        loadFromDisk()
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
        loadConversationHistory(DEFAULT_CONVERSATION_ID, limit)

    fun saveConversationHistory(
        entries: List<String>, limit: Int = 200, explicitlyApproved: Boolean = false
    ): Boolean = saveConversationHistory(DEFAULT_CONVERSATION_ID, entries, limit, explicitlyApproved)

    fun loadConversationHistory(conversationId: String, limit: Int = 200): List<String> =
        synchronized(lock) {
            if (!conversationMemoryEnabled) return@synchronized emptyList()
            loadFromDisk()
            requireValidConversationId(conversationId)
            if (limit <= 0) emptyList()
            else conversations[conversationId].orEmpty().takeLast(limit)
        }

    fun saveConversationHistory(
        conversationId: String,
        entries: List<String>,
        limit: Int = 200,
        explicitlyApproved: Boolean = false
    ): Boolean = synchronized(lock) {
        if (!conversationMemoryEnabled || !explicitlyApproved) return@synchronized false
        loadFromDisk()
        if (!isValidConversationId(conversationId)) return@synchronized false
        if (limit !in 1..MAX_CONVERSATION_ENTRIES) return@synchronized false
        val normalizedEntries = entries.filter { it.isNotBlank() }
        if (normalizedEntries.any { it.length > MAX_CONVERSATION_ENTRY_CHARS }) return@synchronized false
        if (conversationId !in conversations && conversations.size >= MAX_CONVERSATIONS) return@synchronized false
        val before = conversations.mapValues { it.value.toMutableList() }
        conversations[conversationId] = normalizedEntries.takeLast(limit).toMutableList()
        try {
            persistHistory()
            true
        } catch (_: Exception) {
            conversations = LinkedHashMap(before)
            false
        }
    }

    fun listConversationIds(): List<String> = synchronized(lock) {
        if (!conversationMemoryEnabled) return@synchronized emptyList()
        loadFromDisk()
        conversations.keys.toList()
    }

    fun deleteConversation(conversationId: String): Boolean = synchronized(lock) {
        loadFromDisk(includeConversationHistory = true)
        requireValidConversationId(conversationId)
        if (conversationId !in conversations) return@synchronized false
        val before = conversations.mapValues { it.value.toMutableList() }
        conversations.remove(conversationId)
        try {
            persistHistory()
            true
        } catch (_: Exception) {
            conversations = LinkedHashMap(before)
            false
        }
    }

    fun clearConversationHistory(): Boolean = deleteConversation(DEFAULT_CONVERSATION_ID)

    fun clearAllConversationHistory(): Boolean = synchronized(lock) {
        loadFromDisk(includeConversationHistory = true)
        val before = conversations.mapValues { it.value.toMutableList() }
        conversations.clear()
        try {
            persistHistory()
            true
        } catch (_: Exception) {
            conversations = LinkedHashMap(before)
            false
        }
    }

    /** Reload after an authenticated DATA archive restore. */
    fun reload() = synchronized(lock) { loadFromDisk() }

    fun legacyMigrationStatus(): String = synchronized(lock) {
        if (legacyFiles().isEmpty()) "NONE" else "LEGACY_PRESENT"
    }

    /**
     * Read and encrypt legacy sources only after explicit approval.
     * Original plaintext files remain untouched until a second explicit purge action.
     */
    fun migrateLegacyData(explicitlyApproved: Boolean): String {
        if (!explicitlyApproved) return "APPROVAL_REQUIRED"
        return synchronized(lock) {
            loadFromDisk()
            val legacyKnowledgeFile = legacyKnowledgeJournal?.takeIf { it.exists() }?.also(::ensureSafeFile)
            val legacyHistoryFile = legacyHistoryJournal?.takeIf { it.exists() }?.also(::ensureSafeFile)
            if (legacyKnowledgeFile == null && legacyHistoryFile == null) return@synchronized "NOT_REQUIRED"
            if (legacyHistoryFile != null && !conversationMemoryEnabled) {
                return@synchronized "CONVERSATION_MEMORY_DISABLED"
            }

            val beforeKnowledge = knowledge.toList()
            val beforeConversations = conversations.mapValues { it.value.toMutableList() }
            try {
                val legacyKnowledge = legacyKnowledgeFile?.let { file ->
                    decodeLegacyKnowledge(file.readLines(Charsets.UTF_8))
                }.orEmpty()
                knowledge = (knowledge + legacyKnowledge)
                    .distinctBy {
                        "${it.title.trim().lowercase()}|${it.content.trim().lowercase()}|${it.source.orEmpty().trim().lowercase()}"
                    }.toMutableList()

                val legacyHistory = legacyHistoryFile?.let { file ->
                    decodeLegacyHistory(file.readLines(Charsets.UTF_8))
                }.orEmpty()
                val currentHistory = conversations[DEFAULT_CONVERSATION_ID].orEmpty()
                val alreadyIncluded = legacyHistory.isEmpty() ||
                    currentHistory.takeLast(legacyHistory.size) == legacyHistory
                val migratedDefaultHistory = (
                    if (alreadyIncluded) currentHistory else currentHistory + legacyHistory
                ).takeLast(MAX_CONVERSATION_ENTRIES).toMutableList()
                if (legacyHistoryFile != null || migratedDefaultHistory.isNotEmpty()) {
                    conversations[DEFAULT_CONVERSATION_ID] = migratedDefaultHistory
                }

                legacyKnowledgeFile?.let { backupLegacyJournal(it, KNOWLEDGE_AAD) }
                legacyHistoryFile?.let { backupLegacyJournal(it, HISTORY_AAD) }
                persistKnowledge()
                if (legacyHistoryFile != null) persistHistory()

                val verifiedKnowledge = decodeKnowledge(
                    decrypt(readJournalBytes(knowledgeJournal), KNOWLEDGE_AAD)
                )
                val verifiedHistory = if (legacyHistoryFile != null) decodeHistory(
                    decrypt(readJournalBytes(historyJournal), HISTORY_AAD)
                ) else history
                check(verifiedKnowledge == knowledge) {
                    "Vérification après migration des connaissances échouée ; source conservée."
                }
                check(verifiedHistory == history) {
                    "Vérification après migration de l'historique échouée ; source conservée."
                }
                "VERIFIED_PENDING_PURGE"
            } catch (failure: Exception) {
                knowledge = beforeKnowledge.toMutableList()
                conversations = LinkedHashMap(beforeConversations)
                throw failure
            }
        }
    }

    /** Delete legacy plaintext only after a second explicit approval and backup verification. */
    fun purgeLegacyPlaintextSources(explicitlyApproved: Boolean): Boolean {
        if (!explicitlyApproved) return false
        return synchronized(lock) {
            val status = migrateLegacyData(explicitlyApproved = true)
            if (status == "NOT_REQUIRED") return@synchronized true
            if (status != "VERIFIED_PENDING_PURGE") return@synchronized false
            val sources = legacyFiles()
            sources.forEach { source ->
                val aad = if (source == legacyKnowledgeJournal) KNOWLEDGE_AAD else HISTORY_AAD
                val backup = File(source.parentFile, source.name + ".pre-encryption.bak.enc")
                ensureSafeFile(backup)
                check(backup.isFile && decrypt(backup.readBytes(), aad)
                    .toByteArray(StandardCharsets.UTF_8).contentEquals(source.readBytes())) {
                    "Sauvegarde chiffrée de migration absente ou incohérente : ${source.name}"
                }
            }
            sources.all { !it.exists() || it.delete() }
        }
    }

    private fun legacyFiles(): List<File> =
        listOfNotNull(legacyKnowledgeJournal, legacyHistoryJournal)
            .filter { it.exists() }
            .onEach(::ensureSafeFile)

    private fun ensureSafeFile(file: File) {
        require(!Files.isSymbolicLink(file.toPath())) {
            "Fichier DATA symbolique refusé : ${file.name}"
        }
        require(!file.exists() || file.isFile) {
            "Type de fichier DATA invalide : ${file.name}"
        }
    }

    private fun loadFromDisk(includeConversationHistory: Boolean = conversationMemoryEnabled) {
        ensureSafeFile(knowledgeJournal)
        ensureSafeFile(historyJournal)
        knowledge = if (knowledgeJournal.isFile) {
            decodeKnowledge(decrypt(readJournalBytes(knowledgeJournal), KNOWLEDGE_AAD))
        } else mutableListOf()

        conversations.clear()
        if (includeConversationHistory && historyJournal.isFile) {
            decodeHistory(decrypt(readJournalBytes(historyJournal), HISTORY_AAD))
        }
    }

    /**
     * Keep a byte-for-byte recovery copy of the legacy source, encrypted with
     * the same Keystore key and the journal-specific authenticated context.
     */
    private fun backupLegacyJournal(source: File, aad: ByteArray) {
        val backup = File(source.parentFile, source.name + ".pre-encryption.bak.enc")
        if (!backup.exists()) {
            writeEncrypted(backup, source.readBytes(), aad)
        }
        val recovered = decrypt(backup.readBytes(), aad).toByteArray(StandardCharsets.UTF_8)
        check(backup.isFile && recovered.contentEquals(source.readBytes())) {
            "La sauvegarde chiffrée préalable du journal ${source.name} est absente ou incohérente ; migration interrompue."
        }
    }

    private fun persistKnowledge(values: List<OrionKnowledgeItem> = knowledge) {
        val payload = values.joinToString("\n") { item ->
            listOf(item.title, item.content, item.source.orEmpty()).joinToString("\t") { encode(it) }
        }
        writeEncrypted(knowledgeJournal, payload.toByteArray(StandardCharsets.UTF_8), KNOWLEDGE_AAD)
    }

    private fun persistHistory() {
        val lines = mutableListOf(HISTORY_SESSIONS_MAGIC)
        conversations.toSortedMap().forEach { (conversationId, entries) ->
            // A session header preserves intentionally empty conversations across restarts.
            lines += encode(conversationId) + "\t"
            entries.takeLast(MAX_CONVERSATION_ENTRIES).forEach { entry ->
                lines += encode(conversationId) + "\t" + encode(entry)
            }
        }
        writeEncrypted(
            historyJournal,
            lines.joinToString("\n").toByteArray(StandardCharsets.UTF_8),
            HISTORY_AAD
        )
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
        }.toMutableList().also { items ->
            require(items.size <= MAX_KNOWLEDGE_ITEMS) { "Journal de connaissances trop volumineux." }
            require(items.all { it.title.length <= MAX_KNOWLEDGE_TITLE_CHARS && it.content.length <= MAX_KNOWLEDGE_CONTENT_CHARS && (it.source?.length ?: 0) <= MAX_KNOWLEDGE_SOURCE_CHARS }) {
                "Entrée de connaissance chiffrée trop volumineuse."
            }
        }

    private fun decodeHistory(plain: String): MutableList<String> {
        val lines = plain.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.firstOrNull() == HISTORY_SESSIONS_MAGIC) {
            val restored = linkedMapOf<String, MutableList<String>>()
            lines.drop(1).forEach { line ->
                require(line.contains('\t')) { "Entrée de conversation chiffrée malformée." }
                val id = decode(line.substringBefore('\t'))
                requireValidConversationId(id)
                require(id in restored || restored.size < MAX_CONVERSATIONS) { "Trop de conversations dans le journal chiffré." }
                val bucket = restored.getOrPut(id) { mutableListOf() }
                val encodedEntry = line.substringAfter('\t')
                if (encodedEntry.isNotEmpty()) {
                    val entry = decode(encodedEntry)
                    require(entry.isNotBlank()) { "Entrée de conversation chiffrée vide." }
                    require(entry.length <= MAX_CONVERSATION_ENTRY_CHARS) { "Entrée de conversation chiffrée trop volumineuse." }
                    require(bucket.size < MAX_CONVERSATION_ENTRIES) {
                        "Conversation chiffrée trop volumineuse."
                    }
                    bucket += entry
                }
            }
            conversations = restored
            return restored[DEFAULT_CONVERSATION_ID]?.toMutableList() ?: mutableListOf()
        }
        // Backward compatibility: the previous flat journal becomes "default".
        val legacy = lines.map { line ->
            decode(line).also { require(it.isNotBlank()) { "Entrée d'historique chiffrée vide." } }
        }.takeLast(MAX_CONVERSATION_ENTRIES).toMutableList()
        conversations = linkedMapOf(DEFAULT_CONVERSATION_ID to legacy)
        return legacy.toMutableList()
    }

    private fun isValidConversationId(id: String): Boolean =
        Regex("[A-Za-z0-9_-]{1,64}").matches(id)

    private fun requireValidConversationId(id: String) {
        require(isValidConversationId(id)) { "Identifiant de conversation invalide." }
    }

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


    private fun readJournalBytes(file: File): ByteArray {
        require(file.isFile && file.length() in MIN_ENCRYPTED_JOURNAL_BYTES..MAX_ENCRYPTED_JOURNAL_BYTES) {
            "Journal DATA absent, vide ou trop volumineux."
        }
        return file.readBytes()
    }

    private fun writeEncrypted(file: File, plain: ByteArray, aad: ByteArray) {
        require(plain.size.toLong() <= MAX_ENCRYPTED_JOURNAL_BYTES - MAX_ENVELOPE_OVERHEAD_BYTES) {
            "Journal DATA dépasse la taille maximale autorisée."
        }
        val parent = file.parentFile ?: error("Répertoire DATA chiffré absent.")
        require(parent.mkdirs() || parent.isDirectory) { "Impossible de créer le répertoire DATA." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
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

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "orion_data_aes_gcm_v1"
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
        const val TAG_BYTES = TAG_BITS / 8
        val MAGIC = "ORIONDATA1".toByteArray(StandardCharsets.US_ASCII)
        val KNOWLEDGE_AAD = "ORION-DATA-KNOWLEDGE-v1".toByteArray(StandardCharsets.UTF_8)
        val HISTORY_AAD = "ORION-DATA-HISTORY-v1".toByteArray(StandardCharsets.UTF_8)
        const val DEFAULT_CONVERSATION_ID = "default"
        const val MAX_CONVERSATION_ENTRIES = 200
        const val MAX_CONVERSATIONS = 50
        const val MAX_CONVERSATION_ENTRY_CHARS = 8_000
        const val MAX_KNOWLEDGE_ITEMS = 5_000
        const val MAX_KNOWLEDGE_TITLE_CHARS = 300
        const val MAX_KNOWLEDGE_CONTENT_CHARS = 8_000
        const val MAX_KNOWLEDGE_SOURCE_CHARS = 2_000
        const val MAX_ENCRYPTED_JOURNAL_BYTES = 16L * 1024L * 1024L
        const val MAX_ENVELOPE_OVERHEAD_BYTES = 64
        const val MIN_ENCRYPTED_JOURNAL_BYTES = 1L
        const val HISTORY_SESSIONS_MAGIC = "ORION-HISTORY-SESSIONS-V1"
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
