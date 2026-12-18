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
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed encrypted persistence for structured ORION memory.
 * The encryption key is non-exportable and bound to this Android installation.
 * Portable transfers must use OrionDataBackupManager's passphrase-encrypted archive.
 */
data class AndroidPortableMemoryImportResult(
    val status: String,
    val importedIds: List<String> = emptyList(),
    val identicalIds: List<String> = emptyList(),
    val conflictIds: List<String> = emptyList(),
    val failedIds: List<String> = emptyList()
)

class AndroidEncryptedOrionMemoryRepository(
    private val encryptedJournal: File,
    private val legacyPlainJournal: File? = null,
    private val legacySimpleMemoryJournal: File? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis
) : OrionMemoryRepository, OrionStructuredMemoryWriter, UniversalMemoryRepository {
    private val memory = OrionIntelligentMemory(clockMillis = clockMillis)
    private val lock = Any()
    private val random = SecureRandom()

    /** Last persistence failure, retained for actionable diagnostics instead of a silent false. */
    @Volatile
    internal var lastPersistenceFailure: String? = null
        private set

    init {
        synchronized(lock) { reloadFromDiskAndMigrate() }
    }

    override fun remember(
        subject: String, predicate: String, value: String, content: String,
        source: String, confidence: Double, tags: Set<String>
    ): OrionMemoryWriteResult = synchronized(lock) {
        val before = memory.snapshot()
        val result = memory.remember(subject, predicate, value, content, source, confidence, tags)
        // Every explicitly requested legacy write is also indexed by the universal
        // CORE contract, on this same fact and in this same encrypted journal.
        val annotated = annotateForUniversal(result.storedFact)
        val changed = annotated.tags != result.storedFact.tags
        if (result.relation != OrionMemoryRelation.DUPLICATE || changed) {
            memory.restore(memory.snapshot().map { if (it.id == annotated.id) annotated else it })
            try { persist() } catch (failure: Exception) {
                memory.restore(before)
                throw failure
            }
        }
        result.copy(storedFact = annotated)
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

    fun conflicts(): List<Pair<OrionMemoryFact, OrionMemoryFact>> =
        synchronized(lock) { memory.conflicts() }

    fun snapshot(): List<OrionMemoryFact> = synchronized(lock) { memory.snapshot() }

    /** Return only records exposed in the requested universal-memory domain. */
    fun snapshot(domain: MemoryDomain): List<OrionMemoryFact> = synchronized(lock) {
        memory.snapshot().filter { it.explicitUniversalDomain() == domain }
    }

    /** Legacy facts without explicit domain metadata are never hidden or bulk-deleted. */
    fun snapshotUnclassified(): List<OrionMemoryFact> = synchronized(lock) {
        memory.snapshot().filter { it.explicitUniversalDomain() == null }
    }

    /** Read canonical universal records for reconciliation without exposing mutable state. */
    fun snapshotRecords(domain: MemoryDomain): List<MemoryRecord> = synchronized(lock) {
        memory.snapshot().mapNotNull { it.toUniversalRecord() }.filter { it.domain == domain }
    }

    /**
     * Export only explicitly universal records in sync-approved domains.
     * Legacy/unclassified facts and PERSONAL/CONVERSATION/SYSTEM are never exported.
     * Returned byte arrays are transient plaintext; callers must immediately seal
     * them in the authenticated sync envelope and must not persist them as files.
     */
    fun exportPortableRecords(domains: Set<MemoryDomain>): List<ByteArray> = synchronized(lock) {
        val permitted = setOf(MemoryDomain.KNOWLEDGE, MemoryDomain.DOCUMENT, MemoryDomain.TASK)
        require(domains.isNotEmpty() && domains.all { it in permitted }) {
            "Domaines mémoire non autorisés pour l'export."
        }
        memory.snapshot().mapNotNull { fact ->
            val explicitDomain = fact.explicitUniversalDomain()
            if (explicitDomain == null || explicitDomain !in domains) return@mapNotNull null
            val record = fact.toUniversalRecord() ?: return@mapNotNull null
            require(record.fingerprint == universalFingerprint(record.category, record.subject, record.content))
            require(record.id == universalId(record.domain, record.fingerprint))
            PortableMemoryRecordCodec.encode(record)
        }.sortedBy { PortableMemoryRecordCodec.decode(it).id }
    }

    /**
     * Create a passphrase-encrypted offline transfer bundle. The portable records
     * exist only in memory before AES-GCM sealing; callers must clear passphrase.
     */
    fun exportEncryptedPortableBundle(
        domains: Set<MemoryDomain>,
        passphrase: CharArray
    ): ByteArray = synchronized(lock) {
        val records = exportPortableRecords(domains)
        require(records.isNotEmpty() && records.size <= MAX_PORTABLE_TRANSFER_RECORDS)
        val plain = java.io.ByteArrayOutputStream().also { bytes ->
            java.io.DataOutputStream(bytes).use { out ->
                out.write(PORTABLE_TRANSFER_MAGIC)
                out.writeInt(PORTABLE_TRANSFER_VERSION)
                out.writeInt(records.size)
                records.forEach { record ->
                    out.writeInt(record.size)
                    out.write(record)
                }
            }
        }.toByteArray()
        require(plain.size <= MAX_PORTABLE_TRANSFER_BYTES)
        try {
            OrionDataBackupCipher().encrypt(plain, passphrase)
        } finally {
            plain.fill(0)
            records.forEach { it.fill(0) }
        }
    }

    /** Decrypt and structurally validate the complete bundle before importing. */
    fun importEncryptedPortableBundle(
        envelope: ByteArray,
        passphrase: CharArray,
        approvedDomains: Set<MemoryDomain>,
        explicitlyApproved: Boolean
    ): AndroidPortableMemoryImportResult {
        if (!explicitlyApproved) return AndroidPortableMemoryImportResult("APPROVAL_REQUIRED")
        require(envelope.size <= MAX_PORTABLE_TRANSFER_BYTES + 128)
        val plain = OrionDataBackupCipher().decrypt(envelope, passphrase)
        require(plain.size <= MAX_PORTABLE_TRANSFER_BYTES)
        val records = ArrayList<ByteArray>()
        try {
            val input = java.io.DataInputStream(java.io.ByteArrayInputStream(plain))
            val magic = ByteArray(PORTABLE_TRANSFER_MAGIC.size).also(input::readFully)
            require(magic.contentEquals(PORTABLE_TRANSFER_MAGIC))
            require(input.readInt() == PORTABLE_TRANSFER_VERSION)
            val count = input.readInt()
            require(count in 1..MAX_PORTABLE_TRANSFER_RECORDS)
            repeat(count) {
                val size = input.readInt()
                require(size in 1..PortableMemoryRecordCodec.MAX_RECORD_BYTES && size <= input.available())
                records += ByteArray(size).also(input::readFully)
            }
            require(input.available() == 0)
            return importPortableRecords(records, approvedDomains, explicitlyApproved = true)
        } finally {
            plain.fill(0)
            records.forEach { it.fill(0) }
        }
    }

    /**
     * Import a fully prevalidated portable batch into the Keystore-backed journal.
     * Conflicts block the complete batch before its first write. Per-record journal
     * writes remain atomic; an unexpected storage failure is reported, never hidden.
     */
    fun importPortableRecords(
        payloads: List<ByteArray>,
        approvedDomains: Set<MemoryDomain>,
        explicitlyApproved: Boolean
    ): AndroidPortableMemoryImportResult = synchronized(lock) {
        if (!explicitlyApproved) return@synchronized AndroidPortableMemoryImportResult("APPROVAL_REQUIRED")
        val permitted = setOf(MemoryDomain.KNOWLEDGE, MemoryDomain.DOCUMENT, MemoryDomain.TASK)
        require(approvedDomains.isNotEmpty() && approvedDomains.all { it in permitted })
        require(payloads.isNotEmpty() && payloads.size <= 64)
        require(payloads.sumOf { it.size.toLong() } <= 4L * 1024 * 1024)
        val incoming = payloads.map(PortableMemoryRecordCodec::decode)
        require(incoming.all { it.domain in approvedDomains })
        require(incoming.map { it.id }.toSet().size == incoming.size)
        incoming.forEach { record ->
            require(record.fingerprint == universalFingerprint(record.category, record.subject, record.content))
            require(record.id == universalId(record.domain, record.fingerprint))
            require(record.tags.none { it.startsWith(UNIVERSAL_TAG_PREFIX) })
        }
        val identical = mutableListOf<String>()
        val conflicts = mutableListOf<String>()
        val newRecords = mutableListOf<MemoryRecord>()
        incoming.forEach { record ->
            val existing = get(record.id)
            when {
                existing == null -> {
                    val sameFingerprint = findByFingerprint(record.domain, record.fingerprint)
                    if (sameFingerprint != null) conflicts += record.id else newRecords += record
                }
                existing == record -> identical += record.id
                else -> conflicts += record.id
            }
        }
        if (conflicts.isNotEmpty()) return@synchronized AndroidPortableMemoryImportResult(
            "CONFLICT_REVIEW_REQUIRED", identicalIds = identical, conflictIds = conflicts
        )
        val before = memory.snapshot()
        val imported = mutableListOf<String>()
        for (record in newRecords) {
            if (upsert(record)) imported += record.id
            else {
                memory.restore(before)
                val rollbackOk = runCatching { persist(); true }.getOrDefault(false)
                return@synchronized AndroidPortableMemoryImportResult(
                    if (rollbackOk) "FAILED" else "PARTIAL_FAILURE",
                    identicalIds = identical,
                    failedIds = newRecords.map { it.id }.filterNot { it in imported }
                )
            }
        }
        AndroidPortableMemoryImportResult("APPLIED", imported, identical)
    }

    /** Reload after an authenticated DATA archive restore. */
    fun reload() = synchronized(lock) { reloadFromDiskAndMigrate() }

    /*
     * Universal CORE adapter. The encrypted journal remains the single durable
     * authority; universal metadata is encoded in reserved tags on the same facts.
     * Existing legacy facts without metadata are exposed as PERSONAL records.
     */
    override fun upsert(record: MemoryRecord): Boolean = synchronized(lock) {
        val fact = record.toUniversalFact()
        val before = memory.snapshot()
        memory.restore(before.filterNot { it.id == record.id } + fact)
        return@synchronized try {
            persist()
            lastPersistenceFailure = null
            true
        } catch (failure: Exception) {
            memory.restore(before)
            lastPersistenceFailure = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}"
            false
        }
    }

    private fun MemoryRecord.toUniversalFact(): OrionMemoryFact {
        require(domain in MemoryDomain.entries)
        require(Regex("[a-f0-9]{32}").matches(id))
        require(subject.isNotBlank() && subject.length <= 300)
        require(content.isNotBlank() && content.length <= 10_000)
        require(category.isNotBlank() && category.length <= 50)
        require(Regex("[a-f0-9]{64}").matches(fingerprint))
        require(fingerprint == universalFingerprint(category, subject, content))
        require(id == universalId(domain, fingerprint))
        require(importance in 0..100)
        require(createdAtEpochMillis >= 0L && updatedAtEpochMillis >= createdAtEpochMillis)
        require(source.length <= 1_000 && tags.size <= 32)
        require(tags.all { it.isNotBlank() && it.length <= 48 && !it.startsWith(UNIVERSAL_TAG_PREFIX) })
        val metadata = setOf(
            universalTag("domain", domain.name),
            universalTag("category", category),
            universalTag("updated", updatedAtEpochMillis.toString()),
            universalTag("importance", importance.toString()),
            universalTag("fingerprint", fingerprint)
        )
        return OrionMemoryFact(
            id = id,
            subject = subject,
            predicate = category,
            value = content,
            content = content,
            source = source,
            createdAtMillis = createdAtEpochMillis,
            confidence = 0.8,
            tags = tags + metadata
        )
    }

    /**
     * Apply a complete projection repair with one encrypted journal write.
     * Removal is restricted to agent-deliverable TASK records; unrelated TASK
     * records can never be deleted by reconciliation.
     */
    fun applyTaskProjectionReconciliation(
        removeIds: Collection<String>,
        upsertRecords: Collection<MemoryRecord>
    ): Boolean = synchronized(lock) {
        if (removeIds.size > 2_048 || upsertRecords.size > 768) return@synchronized false
        val prepared = try {
            upsertRecords.map { record ->
                require(record.domain == MemoryDomain.TASK)
                require(record.category == "agent-deliverable")
                require(record.source.startsWith("orion://agent-tasks/"))
                record.id to record.toUniversalFact()
            }.toMap()
        } catch (failure: Exception) {
            lastPersistenceFailure = "InvalidProjectionPlan: ${failure.javaClass.simpleName}"
            return@synchronized false
        }
        if (prepared.size != upsertRecords.size) return@synchronized false

        val before = memory.snapshot()
        val afterById = before.associateByTo(linkedMapOf()) { it.id }
        removeIds.forEach { id ->
            val current = afterById[id] ?: return@forEach
            if (current.explicitUniversalDomain() == MemoryDomain.TASK &&
                current.explicitUniversalCategory() == "agent-deliverable" &&
                current.source.startsWith("orion://agent-tasks/")
            ) {
                afterById.remove(id)
            }
        }
        prepared.forEach { (id, fact) -> afterById[id] = fact }
        val after = afterById.values.toList()
        if (after == before) {
            lastPersistenceFailure = null
            return@synchronized true
        }
        memory.restore(after)
        try {
            persist()
            lastPersistenceFailure = null
            true
        } catch (failure: Exception) {
            memory.restore(before)
            lastPersistenceFailure = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}"
            false
        }
    }

    override fun get(id: String): MemoryRecord? = synchronized(lock) {
        memory.snapshot().firstOrNull { it.id == id }?.toUniversalRecord()
    }

    override fun findByFingerprint(domain: MemoryDomain, fingerprint: String): MemoryRecord? =
        synchronized(lock) {
            memory.snapshot().asSequence()
                .mapNotNull { it.toUniversalRecord() }
                .firstOrNull { it.domain == domain && it.fingerprint == fingerprint }
        }

    override fun search(request: MemorySearchRequest): List<MemoryRecord> = synchronized(lock) {
        if (request.query.isBlank() || request.limit <= 0) return@synchronized emptyList()
        val terms = request.query.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 1 }.toSet()
        memory.snapshot().mapNotNull { it.toUniversalRecord() }
            .filter { it.domain in request.domains }
            .map { record ->
                val haystack = (record.subject + " " + record.category + " " +
                    record.content + " " + record.tags.joinToString(" ")).lowercase()
                val score = terms.count { it in haystack }
                record to score
            }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<MemoryRecord, Int>> { it.second }
                .thenByDescending { it.first.importance }
                .thenByDescending { it.first.updatedAtEpochMillis }
                .thenBy { it.first.id })
            .take(request.limit)
            .map { it.first }
    }

    override fun count(domain: MemoryDomain?): Long = synchronized(lock) {
        memory.snapshot().count { fact ->
            domain == null || fact.toUniversalRecord()?.domain == domain
        }.toLong()
    }

    override fun delete(id: String): Boolean = synchronized(lock) {
        val before = memory.snapshot()
        if (before.none { it.id == id }) return@synchronized false
        memory.restore(before.filterNot { it.id == id })
        try { persist(); true } catch (_: Exception) {
            memory.restore(before)
            false
        }
    }

    override fun deleteDomain(domain: MemoryDomain): Int = synchronized(lock) {
        lastPersistenceFailure = null
        val before = memory.snapshot()
        // Only delete records whose domain was explicitly written by the universal
        // CORE adapter. Untagged legacy facts are surfaced as PERSONAL for reading,
        // but must not be bulk-deleted by a domain wipe until the user has reviewed
        // and migrated/classified them.
        val kept = before.filter { it.explicitUniversalDomain() != domain }
        val removed = before.size - kept.size
        if (removed == 0) return@synchronized 0
        memory.restore(kept)
        try {
            persist()
            lastPersistenceFailure = null
            removed
        } catch (failure: Exception) {
            memory.restore(before)
            lastPersistenceFailure = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}"
            0
        }
    }

    private fun OrionMemoryFact.explicitUniversalCategory(): String? =
        tags.asSequence()
            .filter { it.startsWith(UNIVERSAL_TAG_PREFIX) }
            .mapNotNull { tag ->
                runCatching {
                    String(
                        Base64.getUrlDecoder().decode(tag.removePrefix(UNIVERSAL_TAG_PREFIX)),
                        StandardCharsets.UTF_8
                    )
                }.getOrNull()
            }
            .mapNotNull { payload ->
                val split = payload.indexOf('=')
                if (split <= 0 || payload.substring(0, split) != "category") null
                else payload.substring(split + 1)
            }
            .firstOrNull()

    private fun OrionMemoryFact.explicitUniversalDomain(): MemoryDomain? =
        tags.asSequence()
            .filter { it.startsWith(UNIVERSAL_TAG_PREFIX) }
            .mapNotNull { tag ->
                runCatching {
                    String(
                        Base64.getUrlDecoder().decode(tag.removePrefix(UNIVERSAL_TAG_PREFIX)),
                        StandardCharsets.UTF_8
                    )
                }.getOrNull()
            }
            .mapNotNull { payload ->
                val split = payload.indexOf('=')
                if (split <= 0 || payload.substring(0, split) != "domain") null
                else runCatching { MemoryDomain.valueOf(payload.substring(split + 1)) }.getOrNull()
            }
            .firstOrNull()

    private fun annotateForUniversal(fact: OrionMemoryFact): OrionMemoryFact {
        val normalized = java.text.Normalizer.normalize(
            "${fact.predicate.trim()}|${fact.subject.trim()}|${fact.content.trim()}".lowercase(java.util.Locale.ROOT),
            java.text.Normalizer.Form.NFD
        ).replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ").trim()
        val fingerprint = java.security.MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val metadata = setOf(
            universalTag("domain", MemoryDomain.PERSONAL.name),
            universalTag("category", fact.predicate),
            universalTag("updated", fact.createdAtMillis.toString()),
            universalTag("importance", (fact.confidence * 100.0).toInt().coerceIn(0, 100).toString()),
            universalTag("fingerprint", fingerprint),
            universalTag("value", fact.value)
        )
        return fact.copy(tags = fact.tags.filterNot { it.startsWith(UNIVERSAL_TAG_PREFIX) }.toSet() + metadata)
    }

    private fun OrionMemoryFact.toUniversalRecord(): MemoryRecord? {
        val metadata = tags.filter { it.startsWith(UNIVERSAL_TAG_PREFIX) }
            .mapNotNull { tag ->
                val payload = runCatching {
                    String(Base64.getUrlDecoder().decode(tag.removePrefix(UNIVERSAL_TAG_PREFIX)),
                        StandardCharsets.UTF_8)
                }.getOrNull() ?: return@mapNotNull null
                val split = payload.indexOf('=')
                if (split <= 0) null else payload.substring(0, split) to payload.substring(split + 1)
            }.toMap()
        val domain = metadata["domain"]?.let { runCatching { MemoryDomain.valueOf(it) }.getOrNull() }
            ?: MemoryDomain.PERSONAL
        val updated = metadata["updated"]?.toLongOrNull() ?: createdAtMillis
        val importance = metadata["importance"]?.toIntOrNull()?.coerceIn(0, 100) ?: 50
        val category = metadata["category"] ?: predicate
        val fingerprint = metadata["fingerprint"] ?: legacyFingerprint(domain, category, subject, content)
        return MemoryRecord(
            id = id, domain = domain, category = category, subject = subject,
            content = content, source = source,
            tags = tags.filterNot { it.startsWith(UNIVERSAL_TAG_PREFIX) }.toSet(),
            createdAtEpochMillis = createdAtMillis, updatedAtEpochMillis = updated,
            importance = importance, fingerprint = fingerprint
        )
    }

    private fun universalTag(key: String, value: String): String =
        UNIVERSAL_TAG_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(
            "$key=$value".toByteArray(StandardCharsets.UTF_8)
        )

    private fun universalFingerprint(category: String, subject: String, content: String): String {
        val normalized = java.text.Normalizer.normalize(
            "${category.trim()}|${subject.trim()}|${content.trim()}".lowercase(java.util.Locale.ROOT),
            java.text.Normalizer.Form.NFD
        ).replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ").trim()
        return java.security.MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun universalId(domain: MemoryDomain, fingerprint: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest("${domain.name}|${fingerprint}".toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(32)

    private fun legacyFingerprint(
        domain: MemoryDomain, category: String, subject: String, content: String
    ): String {
        val bytes = "$domain|$category|$subject|$content".toByteArray(StandardCharsets.UTF_8)
        return java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    private fun reloadFromDiskAndMigrate() {
        val existing = if (encryptedJournal.isFile) {
            decodeFacts(decrypt(encryptedJournal.readBytes()))
        } else emptyList()
        val legacyFacts = legacyPlainJournal?.takeIf { it.isFile }?.let { file ->
            decodeFacts(file.readLines(Charsets.UTF_8).joinToString("\n"))
        }.orEmpty()
        memory.restore((existing + legacyFacts).distinctBy { it.id })

        var migrated = legacyFacts.isNotEmpty()
        legacySimpleMemoryJournal?.takeIf { it.isFile }?.let { file ->
            file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.forEach { line ->
                val fields = line.split('\t')
                require(fields.size == 4) { "Ancien journal mémoire malformé ; migration interrompue." }
                val title = decodeLegacyField(fields[1])
                val content = decodeLegacyField(fields[2])
                val source = decodeLegacyField(fields[3]).ifBlank { "legacy-migration" }
                require(title.isNotBlank() && content.isNotBlank()) {
                    "Ancien élément mémoire invalide ; migration interrompue."
                }
                memory.remember(
                    subject = "Utilisateur",
                    predicate = title,
                    value = content,
                    content = content,
                    source = source,
                    confidence = 0.5,
                    tags = setOf("legacy", "migration")
                )
                migrated = true
            }
        }

        val legacyFiles = listOfNotNull(
            legacyPlainJournal?.takeIf { it.isFile },
            legacySimpleMemoryJournal?.takeIf { it.isFile }
        )
        legacyFiles.forEach(::backupLegacyJournal)
        if (migrated || legacyFiles.isNotEmpty()) {
            persist()
            val verifiedFacts = decodeFacts(decrypt(encryptedJournal.readBytes()))
            check(verifiedFacts == memory.snapshot()) {
                "Vérification après migration mémoire échouée ; sources legacy conservées."
            }
        }
        legacyFiles.forEach { legacy ->
            check(legacy.delete()) {
                "Mémoire chiffrée et vérifiée, mais l'ancien journal ${legacy.name} n'a pas pu être supprimé."
            }
        }
    }

    private fun decodeLegacyField(value: String): String =
        String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)

    fun clear(): Boolean = synchronized(lock) {
        val before = memory.snapshot()
        memory.restore(emptyList())
        try {
            persist()
            true
        } catch (failure: Exception) {
            lastPersistenceFailure = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}"
            memory.restore(before)
            false
        }
    }

    /**
     * Keep a byte-for-byte recovery copy before changing legacy memory.
     * The recovery copy is encrypted with the same Keystore key and authenticated format.
     */
    private fun backupLegacyJournal(source: File) {
        val backup = File(source.parentFile, source.name + ".pre-encryption.bak.enc")
        if (!backup.exists()) {
            val sealed = encrypt(source.readBytes())
            val temporary = File(backup.parentFile, backup.name + ".tmp")
            try {
                FileOutputStream(temporary).use { output ->
                    output.write(sealed)
                    output.fd.sync()
                }
                try {
                    java.nio.file.Files.move(
                        temporary.toPath(), backup.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE
                    )
                } catch (_: Exception) {
                    if (!backup.exists()) java.nio.file.Files.move(temporary.toPath(), backup.toPath())
                }
            } finally {
                temporary.delete()
            }
        }
        val recovered = decrypt(backup.readBytes()).toByteArray(StandardCharsets.UTF_8)
        check(backup.isFile && recovered.contentEquals(source.readBytes())) {
            "La sauvegarde chiffrée préalable du journal ${source.name} est absente ou incohérente ; migration interrompue."
        }
    }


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
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
        cipher.updateAAD(MAGIC)
        val ciphertext = cipher.doFinal(plain)
        return ByteBuffer.allocate(MAGIC.size + nonce.size + ciphertext.size)
            .put(MAGIC).put(nonce).put(ciphertext).array()
    }

    private fun decrypt(envelope: ByteArray): String {
        require(envelope.size >= MAGIC.size + NONCE_BYTES + TAG_BYTES) { "Encrypted memory journal is truncated." }
        val buffer = ByteBuffer.wrap(envelope)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        require(magic.contentEquals(MAGIC)) { "Unknown encrypted ORION memory format." }
        val nonce = ByteArray(NONCE_BYTES).also(buffer::get)
        val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(MAGIC)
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

    private fun encodeFacts(facts: List<OrionMemoryFact>): String =
        facts.joinToString("\n") { fact ->
            listOf(
                fact.id, fact.subject, fact.predicate, fact.value, fact.content,
                fact.source, fact.createdAtMillis.toString(), fact.confidence.toString(),
                fact.tags.sorted().joinToString("\u001f")
            ).joinToString("\t", transform = ::encode)
        }

    private fun decodeFacts(text: String): List<OrionMemoryFact> =
        text.lineSequence().filter(String::isNotBlank).map { line ->
            val f = line.split('\t')
            require(f.size == 9) { "Journal de mémoire chiffré malformé." }
            OrionMemoryFact(
                id = decode(f[0]), subject = decode(f[1]), predicate = decode(f[2]),
                value = decode(f[3]), content = decode(f[4]), source = decode(f[5]),
                createdAtMillis = decode(f[6]).toLong(),
                confidence = decode(f[7]).toDouble(),
                tags = decode(f[8]).split('\u001f').filter(String::isNotBlank).toSet()
            )
        }.toList()

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decode(value: String): String =
        String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "orion.data.memory.aes256.v1"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private const val UNIVERSAL_TAG_PREFIX = "orion-universal-v1:";
        private val PORTABLE_TRANSFER_MAGIC = "ORION-XFER1".toByteArray(StandardCharsets.US_ASCII)
        private const val PORTABLE_TRANSFER_VERSION = 1
        private const val MAX_PORTABLE_TRANSFER_RECORDS = 64
        private const val MAX_PORTABLE_TRANSFER_BYTES = 4 * 1024 * 1024
        private val MAGIC = "ORIONMEM1".toByteArray(StandardCharsets.US_ASCII)
    }
}
