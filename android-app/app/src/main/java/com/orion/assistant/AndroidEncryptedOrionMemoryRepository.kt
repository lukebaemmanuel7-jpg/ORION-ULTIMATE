package com.orion.assistant

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.orion.assistant.core.*
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed encrypted persistence for structured ORION memory.
 * The encryption key is non-exportable and bound to this Android installation.
 * Portable transfers must use OrionDataBackupManager's passphrase-encrypted archive.
 */
class AndroidEncryptedOrionMemoryRepository(
    private val encryptedJournal: File,
    private val legacyPlainJournal: File? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis
) : OrionConflictAwareMemoryRepository {
    private val memory = OrionIntelligentMemory(clockMillis = clockMillis)
    private val lock = Any()
    private val random = SecureRandom()

    init {
        synchronized(lock) {
            when {
                encryptedJournal.isFile -> memory.restore(decodeFacts(decrypt(encryptedJournal.readBytes())))
                legacyPlainJournal?.isFile == true -> {
                    val legacy = decodeFacts(legacyPlainJournal.readLines(Charsets.UTF_8).joinToString("\n"))
                    memory.restore(legacy)
                    persist()
                    check(legacyPlainJournal.delete()) {
                        "Encrypted memory was written, but legacy plaintext could not be removed."
                    }
                }
            }
        }
    }

    fun remember(
        subject: String, predicate: String, value: String, content: String,
        source: String, confidence: Double = 0.8, tags: Set<String> = emptySet()
    ): OrionMemoryWriteResult = synchronized(lock) {
        val before = memory.snapshot()
        val result = memory.remember(subject, predicate, value, content, source, confidence, tags)
        if (result.relation != OrionMemoryRelation.DUPLICATE) {
            try { persist() } catch (failure: Exception) {
                memory.restore(before)
                throw failure
            }
        }
        result
    }

    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
        synchronized(lock) {
            memory.search(query, limit).map { hit ->
                OrionKnowledgeItem(
                    title = "${hit.fact.subject} — ${hit.fact.predicate}",
                    content = hit.fact.content,
                    source = hit.fact.source
                )
            }
        }

    /** Merge a bounded portable fact snapshot and persist it as one encrypted journal update. */
    fun mergeSnapshot(incoming: List<OrionMemoryFact>): Boolean = synchronized(lock) {
        if (incoming.size > 10_000 || incoming.any {
            it.subject.length > 500 || it.predicate.length > 500 || it.value.length > 4_000 ||
                it.content.length > 12_000 || it.source.length > 2_000 || it.tags.size > 64
        }) return@synchronized false
        val before = memory.snapshot()
        val merged = LinkedHashMap<String, OrionMemoryFact>()
        val triples = mutableSetOf<String>()
        (before + incoming).forEach { fact ->
            val triple = listOf(fact.subject, fact.predicate, fact.value)
                .joinToString("\u0000") { it.trim().lowercase() }
            if (fact.id !in merged && triples.add(triple)) merged[fact.id] = fact
        }
        return@synchronized try {
            memory.restore(merged.values.toList())
            persist()
            true
        } catch (_: Exception) {
            memory.restore(before)
            false
        }
    }

    fun conflicts(): List<Pair<OrionMemoryFact, OrionMemoryFact>> =
        synchronized(lock) { memory.conflicts() }

    override fun findConflicts(query: String, limit: Int): List<OrionMemoryConflict> = synchronized(lock) {
        if (limit <= 0 || query.isBlank()) return@synchronized emptyList()
        val relevantIds = memory.search(query, limit * 2).mapTo(mutableSetOf()) { it.fact.id }
        memory.conflicts().asSequence()
            .filter { (first, second) -> first.id in relevantIds || second.id in relevantIds }
            .take(limit)
            .map { (first, second) ->
                OrionMemoryConflict(
                    subject = first.subject,
                    predicate = first.predicate,
                    previousValue = first.value,
                    currentValue = second.value,
                    previousSource = first.source,
                    currentSource = second.source
                )
            }
            .toList()
    }

    fun snapshot(): List<OrionMemoryFact> = synchronized(lock) { memory.snapshot() }

    private fun persist() {
        val parent = encryptedJournal.parentFile ?: error("Encrypted DATA journal has no parent.")
        require(parent.mkdirs() || parent.isDirectory) { "Cannot create encrypted DATA directory." }
        val plain = encodeFacts(memory.snapshot()).toByteArray(StandardCharsets.UTF_8)
        val sealed = encrypt(plain)
        val temporary = File(parent, encryptedJournal.name + ".tmp")
        try {
            FileOutputStream(temporary).use { out -> out.write(sealed); out.fd.sync() }
            try {
                java.nio.file.Files.move(
                    temporary.toPath(), encryptedJournal.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                java.nio.file.Files.move(
                    temporary.toPath(), encryptedJournal.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally { temporary.delete() }
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad(V2_MAGIC, MEMORY_CONTEXT))
        val ciphertext = cipher.doFinal(plain)
        return ByteBuffer.allocate(V2_MAGIC.size + nonce.size + ciphertext.size)
            .put(V2_MAGIC).put(nonce).put(ciphertext).array()
    }

    private fun decrypt(envelope: ByteArray): String {
        require(envelope.size >= MAGIC.size + NONCE_BYTES + TAG_BYTES) { "Encrypted memory journal is truncated." }
        val buffer = ByteBuffer.wrap(envelope)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        val authenticatedData = when {
            magic.contentEquals(MAGIC) -> MAGIC // Existing installation-bound v1 journal.
            magic.contentEquals(V2_MAGIC) -> aad(V2_MAGIC, MEMORY_CONTEXT)
            else -> throw IllegalArgumentException("Unknown encrypted ORION memory format.")
        }
        val nonce = ByteArray(NONCE_BYTES).also(buffer::get)
        val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(authenticatedData)
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun aad(magic: ByteArray, context: String): ByteArray {
        val contextBytes = context.toByteArray(StandardCharsets.UTF_8)
        return ByteBuffer.allocate(magic.size + 4 + contextBytes.size)
            .put(magic).putInt(contextBytes.size).put(contextBytes).array()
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

    private fun encodeFacts(facts: List<OrionMemoryFact>): String =
        OrionMemoryJournalCodec.encode(facts)

    private fun decodeFacts(text: String): List<OrionMemoryFact> =
        OrionMemoryJournalCodec.decode(text)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "orion.data.memory.aes256.v1"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private const val MEMORY_CONTEXT = "memory/facts.tsv"
        private val MAGIC = "ORIONMEM1".toByteArray(StandardCharsets.US_ASCII)
        private val V2_MAGIC = "ORIONMEM2".toByteArray(StandardCharsets.US_ASCII)
    }
}
