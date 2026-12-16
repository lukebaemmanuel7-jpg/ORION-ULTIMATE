package com.orion.assistant.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.CodingErrorAction
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted, atomic persistence for the dedicated federation-revocation outbox.
 * Exact signed event bytes are immutable across updates and process restarts.
 */
class AndroidKeystoreFederationRevocationOutboxStore(
    context: Context,
    private val maxEntries: Int = OrionFederationRevocationOutbox.DEFAULT_CAPACITY,
    storageDirectory: java.io.File? = null,
    keyAlias: String = KEY_ALIAS
) : OrionFederationRevocationOutboxStore {
    private val appContext = context.applicationContext
    private val storageDir = storageDirectory ?: appContext.noBackupFilesDir
    private val storeKeyAlias = keyAlias
    private val file = AtomicFile(java.io.File(storageDir, FILE_NAME))
    private val archiveFile = AtomicFile(java.io.File(storageDir, ARCHIVE_FILE_NAME))
    private val federationGate = AndroidOrionFederationGate(context)

    init {
        require(maxEntries in 1..OrionFederationRevocationOutbox.MAX_CAPACITY)
        require(storageDir.isDirectory || storageDir.mkdirs())
    }

    @Synchronized
    override fun loadAll(): List<OrionFederationRevocationOutboxEntry> = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        val base = file.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        if (!base.exists() && !backup.exists()) {
            check(existingKey() == null) {
                "Outbox de révocation absent alors que sa clé existe; récupération requise."
            }
            emptyList()
        } else {
            require((!base.exists() || base.isFile) && !Files.isSymbolicLink(base.toPath()) &&
                (!backup.exists() || backup.isFile) && !Files.isSymbolicLink(backup.toPath()))
            val encrypted = file.openRead().use { it.readBytes() }
            require(encrypted.size in (MAGIC.size + NONCE_BYTES + TAG_BYTES + 8)..MAX_FILE_BYTES)
            require(encrypted.copyOfRange(0, MAGIC.size).contentEquals(MAGIC))
            val nonce = encrypted.copyOfRange(MAGIC.size, MAGIC.size + NONCE_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, existingKey()
                ?: error("Clé de l'outbox de révocation absente; récupération requise."),
                GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(MAGIC)
            val clear = cipher.doFinal(encrypted.copyOfRange(MAGIC.size + NONCE_BYTES, encrypted.size))
            try {
                val storedVersion = DataInputStream(ByteArrayInputStream(clear)).readInt()
                val decoded = decode(clear).also {
                    require(it.size <= maxEntries && it.all(::validEntry))
                }
                // V1 leases were timestamp-fenced and cannot safely survive a
                // process upgrade. Requeue them immediately, then atomically
                // persist the normalized V2 snapshot before exposing it.
                if (storedVersion == LEGACY_VERSION) writeSnapshot(decoded)
                decoded
            } finally {
                clear.fill(0)
            }
        }
    }

    @Synchronized
    override fun put(entry: OrionFederationRevocationOutboxEntry): Boolean =
        synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen() runCatching {
            require(validEntry(entry))
            val current = loadAll().associateBy { it.eventId }.toMutableMap()
            val previous = current[entry.eventId]
            if (previous != null) {
                require(previous.eventSha256 == entry.eventSha256 &&
                    MessageDigest.isEqual(previous.eventBytes, entry.eventBytes)) {
                    "Les octets immuables d'une révocation ne peuvent pas être remplacés."
                }
                require(allowedTransition(previous, entry)) {
                    "Transition d'état de révocation interdite."
                }
            } else {
                require(current.size < maxEntries)
            }
            current[entry.eventId] = entry.detachedCopy()
            writeSnapshot(current.values.sortedBy { it.eventId })
        }.isSuccess }

    @Synchronized
    override fun archiveAcknowledged(entry: OrionFederationRevocationOutboxEntry): Boolean =
        synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen() runCatching {
            require(validEntry(entry) &&
                entry.state == OrionFederationRevocationDeliveryState.ACKNOWLEDGED &&
                entry.ackBytes != null)
            val current = loadAll().firstOrNull { it.eventId == entry.eventId }
                ?: error("ACK entry absent from outbox")
            require(sameAcknowledgedSnapshot(current, entry)) {
                "ACK evidence differs from the durable outbox row."
            }
            val archived = loadArchivedAcknowledgements().associateBy { it.eventId }.toMutableMap()
            val previous = archived[entry.eventId]
            if (previous != null) {
                require(sameAcknowledgedSnapshot(previous, entry)) {
                    "Archived ACK identity cannot be rebound."
                }
            } else {
                require(archived.size < MAX_ARCHIVE_ENTRIES)
                archived[entry.eventId] = entry.detachedCopy()
                writeEncryptedSnapshot(archiveFile, ARCHIVE_MAGIC,
                    archived.values.sortedBy { it.eventId },
                    MAX_ARCHIVE_CLEAR_BYTES, MAX_ARCHIVE_FILE_BYTES)
            }
        }.isSuccess }

    @Synchronized
    override fun hasArchivedAcknowledgement(entry: OrionFederationRevocationOutboxEntry): Boolean =
        synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
            runCatching {
                if (entry.state != OrionFederationRevocationDeliveryState.ACKNOWLEDGED ||
                    entry.ackBytes == null) false
                else {
                    val archived = loadArchivedAcknowledgements()
                        .firstOrNull { it.eventId == entry.eventId }
                    archived != null && sameAcknowledgedSnapshot(archived, entry)
                }
            }.getOrDefault(false)
        }

    @Synchronized
    override fun remove(eventId: String): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        runCatching {
            require(EVENT_ID.matches(eventId))
            val current = loadAll().associateBy { it.eventId }.toMutableMap()
            val existing = current[eventId] ?: return@synchronized true
            require(existing.state == OrionFederationRevocationDeliveryState.ACKNOWLEDGED &&
                existing.ackBytes != null &&
                hasArchivedAcknowledgement(existing)) {
                "Une preuve ACK doit être archivée durablement avant suppression."
            }
            current.remove(eventId)
            writeSnapshot(current.values.sortedBy { it.eventId })
            true
        }.getOrDefault(false)
    }

    private fun writeSnapshot(entries: List<OrionFederationRevocationOutboxEntry>) {
        require(entries.size <= maxEntries && entries.all(::validEntry))
        writeEncryptedSnapshot(file, MAGIC, entries, MAX_CLEAR_BYTES, MAX_FILE_BYTES)
    }

    private fun loadArchivedAcknowledgements(): List<OrionFederationRevocationOutboxEntry> =
        readEncryptedSnapshot(archiveFile, ARCHIVE_MAGIC, MAX_ARCHIVE_CLEAR_BYTES,
            MAX_ARCHIVE_FILE_BYTES, MAX_ARCHIVE_ENTRIES)
            .also { require(it.all { entry ->
                entry.state == OrionFederationRevocationDeliveryState.ACKNOWLEDGED &&
                    entry.ackBytes != null && validEntry(entry)
            }) }

    private fun readEncryptedSnapshot(
        target: AtomicFile,
        aad: ByteArray,
        maxClearBytes: Int,
        maxFileBytes: Int,
        maxCount: Int
    ): List<OrionFederationRevocationOutboxEntry> {
        val base = target.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        if (!base.exists() && !backup.exists()) return emptyList()
        require((!base.exists() || base.isFile) && !Files.isSymbolicLink(base.toPath()) &&
            (!backup.exists() || backup.isFile) && !Files.isSymbolicLink(backup.toPath()))
        val encrypted = target.openRead().use { it.readBytes() }
        require(encrypted.size in (aad.size + NONCE_BYTES + TAG_BYTES + 8)..maxFileBytes)
        require(encrypted.copyOfRange(0, aad.size).contentEquals(aad))
        val nonce = encrypted.copyOfRange(aad.size, aad.size + NONCE_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, existingKey()
            ?: error("Clé de l'outbox de révocation absente; récupération requise."),
            GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        val clear = cipher.doFinal(encrypted.copyOfRange(aad.size + NONCE_BYTES, encrypted.size))
        return try {
            require(clear.size <= maxClearBytes)
            decode(clear, maxCount, maxClearBytes).also { require(it.size <= maxCount) }
        } finally {
            clear.fill(0)
        }
    }

    private fun writeEncryptedSnapshot(
        target: AtomicFile,
        aad: ByteArray,
        entries: List<OrionFederationRevocationOutboxEntry>,
        maxClearBytes: Int,
        maxFileBytes: Int
    ) {
        val clear = encode(entries)
        try {
            require(clear.size <= maxClearBytes)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
            cipher.updateAAD(aad)
            val encrypted = aad + nonce + cipher.doFinal(clear)
            require(encrypted.size <= maxFileBytes)
            val stream = target.startWrite()
            try {
                stream.write(encrypted)
                stream.fd.sync()
                target.finishWrite(stream)
            } catch (failure: Exception) {
                target.failWrite(stream)
                throw failure
            }
        } finally {
            clear.fill(0)
        }
    }

    private fun encode(entries: List<OrionFederationRevocationOutboxEntry>): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeInt(VERSION)
            out.writeInt(entries.size)
            entries.forEach { e ->
                out.writeText(e.eventId, 36)
                out.writeText(e.targetDeviceId, 80)
                out.writeText(e.targetSigningKeyId, 64)
                out.writeText(e.responderDeviceId, 80)
                out.writeLong(e.registryVersion)
                out.writeLong(e.createdAtEpochSeconds)
                out.writeLong(e.updatedAtEpochSeconds)
                out.writeLong(e.nextAttemptAtEpochSeconds)
                out.writeInt(e.attempts)
                out.writeText(e.state.name, 24)
                out.writeInt(e.eventBytes.size); out.write(e.eventBytes)
                out.writeText(e.eventSha256, 64)
                out.writeBoolean(e.lastErrorCode != null)
                e.lastErrorCode?.let { out.writeText(it, 64) }
                out.writeBoolean(e.ackBytes != null)
                e.ackBytes?.let { out.writeInt(it.size); out.write(it) }
                out.writeBoolean(e.leaseId != null)
                e.leaseId?.let { out.writeText(it, 36) }
            }
        }
        return buffer.toByteArray()
    }

    private fun decode(
        clear: ByteArray,
        maxCount: Int = maxEntries,
        maxClearBytes: Int = MAX_CLEAR_BYTES
    ): List<OrionFederationRevocationOutboxEntry> {
        require(clear.size in 8..maxClearBytes)
        val input = DataInputStream(ByteArrayInputStream(clear))
        val storedVersion = input.readInt()
        require(storedVersion == LEGACY_VERSION || storedVersion == VERSION)
        val count = input.readInt()
        require(count in 0..maxCount)
        val entries = ArrayList<OrionFederationRevocationOutboxEntry>(count)
        repeat(count) {
            val id = input.readText(36)
            val target = input.readText(80)
            val targetKey = input.readText(64)
            val responder = input.readText(80)
            val registryVersion = input.readLong()
            val created = input.readLong()
            val updated = input.readLong()
            val next = input.readLong()
            val attempts = input.readInt()
            val state = OrionFederationRevocationDeliveryState.valueOf(input.readText(24))
            val eventSize = input.readInt()
            require(eventSize in 1..OrionFederationRevocationJsonCodec.MAX_BYTES &&
                eventSize <= input.available())
            val eventBytes = ByteArray(eventSize).also(input::readFully)
            val digest = input.readText(64)
            val error = if (input.readBoolean()) input.readText(64) else null
            val ack = if (input.readBoolean()) {
                val size = input.readInt()
                require(size in 1..OrionFederationRevocationAckJsonCodec.MAX_BYTES && size <= input.available())
                ByteArray(size).also(input::readFully)
            } else null
            val leaseId = if (storedVersion >= VERSION && input.readBoolean())
                input.readText(36) else null
            val normalizedState = if (storedVersion == LEGACY_VERSION &&
                state == OrionFederationRevocationDeliveryState.IN_FLIGHT)
                OrionFederationRevocationDeliveryState.PENDING else state
            val normalizedNextAttempt = if (storedVersion == LEGACY_VERSION &&
                normalizedState == OrionFederationRevocationDeliveryState.PENDING)
                maxOf(next, updated) else next
            val normalizedError = if (storedVersion == LEGACY_VERSION &&
                state == OrionFederationRevocationDeliveryState.IN_FLIGHT)
                "LEGACY_LEASE_REISSUE_REQUIRED" else error
            entries += OrionFederationRevocationOutboxEntry(id, target, targetKey, responder,
                registryVersion, created, updated, normalizedNextAttempt, attempts,
                normalizedState, eventBytes, digest, normalizedError, ack,
                if (storedVersion >= VERSION) leaseId else null)
        }
        require(input.available() == 0 && entries.map { it.eventId }.distinct().size == entries.size)
        return entries
    }

    private fun sameAcknowledgedSnapshot(
        left: OrionFederationRevocationOutboxEntry,
        right: OrionFederationRevocationOutboxEntry
    ): Boolean =
        left.state == OrionFederationRevocationDeliveryState.ACKNOWLEDGED &&
            right.state == OrionFederationRevocationDeliveryState.ACKNOWLEDGED &&
            left.eventId == right.eventId &&
            left.targetDeviceId == right.targetDeviceId &&
            left.targetSigningKeyId == right.targetSigningKeyId &&
            left.responderDeviceId == right.responderDeviceId &&
            left.registryVersion == right.registryVersion &&
            left.createdAtEpochSeconds == right.createdAtEpochSeconds &&
            left.updatedAtEpochSeconds == right.updatedAtEpochSeconds &&
            left.nextAttemptAtEpochSeconds == right.nextAttemptAtEpochSeconds &&
            left.attempts == right.attempts &&
            left.lastErrorCode == right.lastErrorCode &&
            left.leaseId == null && right.leaseId == null &&
            left.eventSha256 == right.eventSha256 &&
            left.eventBytes.contentEquals(right.eventBytes) &&
            left.ackBytes != null && right.ackBytes != null &&
            left.ackBytes.contentEquals(right.ackBytes)

    private fun validEntry(entry: OrionFederationRevocationOutboxEntry): Boolean {
        if (!entry.hasValidPayload()) return false
        val requiresAck = entry.state in setOf(
            OrionFederationRevocationDeliveryState.ACKNOWLEDGED,
            OrionFederationRevocationDeliveryState.REJECTED,
            OrionFederationRevocationDeliveryState.CONFLICT
        )
        if (!requiresAck) return entry.ackBytes == null
        // Security/protocol failures are quarantined with the exact bounded
        // response bytes, which may be malformed JSON or a valid ACK for a
        // different event. Do not require untrusted evidence to parse as an ACK.
        if (entry.state == OrionFederationRevocationDeliveryState.REJECTED &&
            entry.lastErrorCode in setOf("ACK_VERIFICATION_FAILED", "ACK_CONTEXT_MISMATCH")) {
            val evidence = entry.ackBytes ?: return false
            return evidence.isNotEmpty() &&
                evidence.size <= OrionFederationRevocationAckJsonCodec.MAX_BYTES
        }
        val ack = runCatching {
            OrionFederationRevocationAckJsonCodec.decode(entry.ackBytes!!)
        }.getOrNull() ?: return false
        val event = runCatching {
            OrionFederationRevocationJsonCodec.decode(entry.eventBytes)
        }.getOrNull() ?: return false
        if (!ack.isStructurallyValid() || ack.eventId != entry.eventId ||
            ack.eventFingerprint != entry.eventSha256 ||
            ack.issuerDeviceId != event.issuer.deviceId ||
            ack.targetDeviceId != entry.targetDeviceId ||
            ack.targetSigningKeyId != entry.targetSigningKeyId ||
            ack.responderDeviceId != entry.responderDeviceId ||
            ack.registryVersion != entry.registryVersion) return false
        return when (entry.state) {
            OrionFederationRevocationDeliveryState.ACKNOWLEDGED ->
                ack.result in OrionFederationRevocationOutbox.POSITIVE_RESULTS
            OrionFederationRevocationDeliveryState.CONFLICT ->
                ack.result == "STALE_REGISTRY_VERSION"
            OrionFederationRevocationDeliveryState.REJECTED ->
                ack.result !in OrionFederationRevocationOutbox.POSITIVE_RESULTS &&
                    ack.result != "STALE_REGISTRY_VERSION"
            else -> false
        }
    }

    private fun allowedTransition(
        old: OrionFederationRevocationOutboxEntry,
        new: OrionFederationRevocationOutboxEntry
    ): Boolean {
        if (!sameEvent(old, new) || new.updatedAtEpochSeconds < old.updatedAtEpochSeconds)
            return false
        if (old.state == new.state) {
            if (old.state != OrionFederationRevocationDeliveryState.IN_FLIGHT) {
                // Terminal and queued snapshots are immutable within a state.
                return old.updatedAtEpochSeconds == new.updatedAtEpochSeconds &&
                    old.nextAttemptAtEpochSeconds == new.nextAttemptAtEpochSeconds &&
                    old.attempts == new.attempts && old.lastErrorCode == new.lastErrorCode &&
                    nullableBytesEqual(old.ackBytes, new.ackBytes)
            }
            // The only same-state update is a lease reclamation after process
            // death: monotonic timestamp/attempt count and a fixed audit code.
            return new.updatedAtEpochSeconds > old.updatedAtEpochSeconds &&
                new.leaseId != old.leaseId &&
                new.attempts == old.attempts + 1 &&
                new.lastErrorCode == "DELIVERY_LEASE_EXPIRED" &&
                new.nextAttemptAtEpochSeconds == old.nextAttemptAtEpochSeconds &&
                old.ackBytes == null && new.ackBytes == null
        }
        return when (old.state) {
            OrionFederationRevocationDeliveryState.PENDING ->
                new.state == OrionFederationRevocationDeliveryState.IN_FLIGHT &&
                    new.attempts == old.attempts &&
                    new.nextAttemptAtEpochSeconds == old.nextAttemptAtEpochSeconds &&
                    new.lastErrorCode == old.lastErrorCode &&
                    new.ackBytes == null
            OrionFederationRevocationDeliveryState.IN_FLIGHT -> when (new.state) {
                OrionFederationRevocationDeliveryState.PENDING ->
                    new.attempts == old.attempts + 1 &&
                        new.nextAttemptAtEpochSeconds >= new.updatedAtEpochSeconds &&
                        new.lastErrorCode != null && new.ackBytes == null
                OrionFederationRevocationDeliveryState.ACKNOWLEDGED,
                OrionFederationRevocationDeliveryState.REJECTED,
                OrionFederationRevocationDeliveryState.CONFLICT ->
                    new.attempts == old.attempts &&
                        new.nextAttemptAtEpochSeconds == old.nextAttemptAtEpochSeconds &&
                        new.ackBytes != null
                OrionFederationRevocationDeliveryState.EXHAUSTED ->
                    new.attempts == OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS &&
                        new.nextAttemptAtEpochSeconds == new.updatedAtEpochSeconds &&
                        new.lastErrorCode != null && new.ackBytes == null
                else -> false
            }
            OrionFederationRevocationDeliveryState.ACKNOWLEDGED,
            OrionFederationRevocationDeliveryState.REJECTED,
            OrionFederationRevocationDeliveryState.CONFLICT,
            OrionFederationRevocationDeliveryState.EXHAUSTED -> false
        }
    }

    private fun sameEvent(
        old: OrionFederationRevocationOutboxEntry,
        new: OrionFederationRevocationOutboxEntry
    ): Boolean = old.eventId == new.eventId &&
        old.targetDeviceId == new.targetDeviceId &&
        old.targetSigningKeyId == new.targetSigningKeyId &&
        old.responderDeviceId == new.responderDeviceId &&
        old.registryVersion == new.registryVersion &&
        old.createdAtEpochSeconds == new.createdAtEpochSeconds &&
        old.eventSha256 == new.eventSha256 &&
        old.eventBytes.contentEquals(new.eventBytes)
    private fun nullableBytesEqual(left: ByteArray?, right: ByteArray?): Boolean =
        if (left == null || right == null) left == null && right == null
        else left.contentEquals(right)

    private fun DataOutputStream.writeText(value: String, maxBytes: Int) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        require(bytes.isNotEmpty() && bytes.size <= maxBytes)
        writeInt(bytes.size); write(bytes)
    }

    private fun DataInputStream.readText(maxBytes: Int): String {
        val size = readInt()
        require(size in 1..maxBytes && size <= available())
        val bytes = ByteArray(size).also(::readFully)
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return store.getKey(storeKeyAlias, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(KeyGenParameterSpec.Builder(storeKeyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    companion object {
        private val LOCK = Any()
        private val random = SecureRandom()
        private val MAGIC = "ORION-FEDERATION-REVOCATION-OUTBOX-AEAD-V1".toByteArray(StandardCharsets.US_ASCII)
        private const val FILE_NAME = "orion-federation-revocation-outbox.enc"
        private const val ARCHIVE_FILE_NAME = "orion-federation-revocation-ack-archive.enc"
        private val ARCHIVE_MAGIC = "ORION-FEDERATION-REVOCATION-ACK-ARCHIVE-AEAD-V1".toByteArray(StandardCharsets.US_ASCII)
        private const val MAX_ARCHIVE_ENTRIES = 512
        private const val MAX_ARCHIVE_CLEAR_BYTES = 16 * 1024 * 1024
        private const val MAX_ARCHIVE_FILE_BYTES = MAX_ARCHIVE_CLEAR_BYTES + 256
        private const val KEY_ALIAS = "orion.federation-revocation-outbox.aes256.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val LEGACY_VERSION = 1
        private const val VERSION = 2
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private const val MAX_CLEAR_BYTES = 4 * 1024 * 1024
        private val MAX_FILE_BYTES = MAX_CLEAR_BYTES + MAGIC.size + NONCE_BYTES + TAG_BYTES
        private val EVENT_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    }
}
