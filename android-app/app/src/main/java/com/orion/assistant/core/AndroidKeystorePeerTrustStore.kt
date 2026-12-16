package com.orion.assistant.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persistent Android peer trust registry. The complete identity and consent
 * map is AES-256-GCM encrypted with a non-exportable Android Keystore key.
 *
 * pin() is intended to be called only by OrionPairingProtocol after its
 * explicitApproval gate. pin() grants no sync permission or memory domain.
 */
class AndroidKeystorePeerTrustStore(context: Context) : OrionPeerTrustStore, OrionFederationRevocationStore {
    private val file = AtomicFile(context.applicationContext.noBackupFilesDir.resolve(FILE_NAME))
    private val federationGate = AndroidOrionFederationGate(context)

    override fun isTrusted(deviceId: String, keyId: String): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        val record = readState()[deviceId] ?: return@synchronized false
        record.device.signingKeyId == keyId && record.expiresAtEpochSeconds > nowSeconds()
    }

    override fun pin(device: OrionFederatedDevice): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        require(device.isValid()) { "Identité fédérée invalide." }
        val state = readState()
        val existing = state[device.deviceId]
        val now = nowSeconds()
        if (existing != null) {
            require(existing.device.signingKeyId == device.signingKeyId) {
                "Un autre fingerprint est déjà épinglé pour cet appareil; révocation requise."
            }
            require(existing.expiresAtEpochSeconds != REVOKED_TOMBSTONE) {
                "Cette identité est révoquée; un nouvel identifiant d'appareil est requis."
            }
            if (existing.expiresAtEpochSeconds > now) return@synchronized false
            state.remove(device.deviceId)
        }
        require(state.values.none { it.device.signingKeyId == device.signingKeyId }) {
            "Cette clé est déjà liée à un autre identifiant d'appareil."
        }
        state[device.deviceId] = TrustedPeerRecord(
            device = device,
            pinnedAtEpochSeconds = now,
            expiresAtEpochSeconds = Long.MAX_VALUE,
            permissions = emptySet(),
            allowedDomains = emptySet()
        )
        writeState(state)
        true
    }

    override fun revoke(deviceId: String, explicitlyApproved: Boolean): Boolean {
        if (explicitlyApproved != true || !DEVICE_ID.matches(deviceId)) return false
        synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
            val state = readState()
            val existing = state[deviceId] ?: return false
            if (existing.expiresAtEpochSeconds == REVOKED_TOMBSTONE) return false
            // Keep the identity fingerprint as an encrypted tombstone. Removing the
            // row would allow a later pairing to silently resurrect the same identity.
            state[deviceId] = existing.copy(
                expiresAtEpochSeconds = REVOKED_TOMBSTONE,
                permissions = emptySet(),
                allowedDomains = emptySet(),
                revocationEventId = null,
                revocationFingerprint = null,
                revocationRegistryVersion = 0L
            )
            writeState(state)
            return true
        }
    }

    /** Hold the trust-registry process lock across issuer authorization, signature
     * verification and the atomic tombstone/replay write to prevent issuer-revocation TOCTOU. */
    fun verifyAndApplyFederationRevocation(
        event: OrionFederationRevocation,
        verifier: OrionSignatureVerifier,
        issuerHasRevocationAuthority: (OrionFederatedDevice) -> Boolean
    ): OrionRevocationApplyResult = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        if (!event.isStructurallyValid() || event.issuedAtEpochSeconds > nowSeconds()) {
            return@synchronized OrionRevocationApplyResult.REJECTED
        }
        OrionFederationRevocationProtocol.verifyAndApply(
            event,
            verifier,
            { issuer ->
                val pinned = readState()[issuer.deviceId]
                pinned != null &&
                    pinned.expiresAtEpochSeconds > nowSeconds() &&
                    pinned.device.signingKeyId == issuer.signingKeyId &&
                    pinned.device.signingPublicKey.contentEquals(issuer.signingPublicKey) &&
                    pinned.device.protocolVersion == issuer.protocolVersion &&
                    pinned.device.keyAgreementPublicKey.contentEquals(issuer.keyAgreementPublicKey) &&
                    issuerHasRevocationAuthority(issuer)
            },
            this
        )
    }

    /** Apply a previously authenticated federation event in the same encrypted
     * AtomicFile transaction as its permanent peer tombstone and replay marker. */
    override fun applyAtomically(event: OrionFederationRevocation): OrionRevocationApplyResult =
        synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
            if (!event.isStructurallyValid()) return@synchronized OrionRevocationApplyResult.REJECTED
            val state = try { readState() } catch (_: Exception) {
                return@synchronized OrionRevocationApplyResult.STORAGE_FAILURE
            }
            val fingerprint = event.fingerprint()
            state.values.firstOrNull { it.revocationEventId == event.eventId }?.let { prior ->
                return@synchronized if (prior.revocationFingerprint == fingerprint) {
                    OrionRevocationApplyResult.ALREADY_APPLIED
                } else {
                    OrionRevocationApplyResult.REJECTED
                }
            }
            val currentVersion = state.values.maxOfOrNull { it.revocationRegistryVersion } ?: 0L
            if (event.registryVersion != currentVersion + 1L) {
                return@synchronized OrionRevocationApplyResult.STALE_REGISTRY_VERSION
            }
            val existing = state[event.targetDeviceId]
                ?: return@synchronized OrionRevocationApplyResult.REJECTED
            if (existing.device.signingKeyId != event.targetSigningKeyId) {
                return@synchronized OrionRevocationApplyResult.REJECTED
            }
            if (existing.revocationEventId != null ||
                existing.revocationRegistryVersion > 0L) {
                return@synchronized OrionRevocationApplyResult.REJECTED
            }
            state[event.targetDeviceId] = existing.copy(
                expiresAtEpochSeconds = REVOKED_TOMBSTONE,
                permissions = emptySet(),
                allowedDomains = emptySet(),
                revocationEventId = event.eventId,
                revocationFingerprint = fingerprint,
                revocationRegistryVersion = event.registryVersion
            )
            return@synchronized try {
                writeState(state)
                OrionRevocationApplyResult.APPLIED
            } catch (_: Exception) {
                OrionRevocationApplyResult.STORAGE_FAILURE
            }
        }

    /** Grant a narrow permission and domain set only after a separate UI approval. */
    fun grantSyncAccess(
        deviceId: String,
        keyId: String,
        permissions: Set<String>,
        domains: Set<String>,
        explicitlyApproved: Boolean,
        authorizationTtlSeconds: Long = DEFAULT_AUTHORIZATION_TTL_SECONDS
    ): Boolean {
        if (explicitlyApproved != true || !DEVICE_ID.matches(deviceId)) return false
        if (authorizationTtlSeconds !in MIN_AUTHORIZATION_TTL_SECONDS..MAX_AUTHORIZATION_TTL_SECONDS) return false
        if (!permissions.all { it in ALLOWED_PERMISSIONS } || !domains.all { it in ALLOWED_DOMAINS }) {
            return false
        }
        synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
            val state = readState()
            val record = state[deviceId] ?: return false
            val now = nowSeconds()
            if (record.device.signingKeyId != keyId || record.expiresAtEpochSeconds <= now) return false
            state[deviceId] = record.copy(
                // This operation requires fresh explicit approval. Treat it as a renewal,
                // not as a narrowing operation: otherwise a previously short grant
                // could never be extended even after the user approves again.
                expiresAtEpochSeconds = now + authorizationTtlSeconds,
                permissions = permissions.toSet(),
                allowedDomains = domains.toSet()
            )
            writeState(state)
            return true
        }
    }

    fun isAuthorized(deviceId: String, keyId: String, permission: String, domain: String? = null): Boolean =
        synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
            val record = readState()[deviceId] ?: return@synchronized false
            record.device.signingKeyId == keyId &&
                record.expiresAtEpochSeconds > nowSeconds() &&
                permission in record.permissions &&
                (domain == null || domain in record.allowedDomains)
        }

    fun listTrustedPeers(): List<TrustedPeerRecord> = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        readState().values.sortedBy { it.device.deviceId }
    }

    /**
     * Linearizes a network send against revocation and consent changes.
     * The trust-registry lock remains held for the complete operation: once a
     * revocation commits, no later operation can enter this authorized section.
     * Keep the callback bounded to one transport exchange; never call UI code here.
     */
    fun <T> withAuthorizedPeer(
        peer: OrionFederatedDevice,
        permission: String,
        domain: String,
        operation: () -> T
    ): T? = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        if (!peer.isValid() || permission !in ALLOWED_PERMISSIONS ||
            domain !in ALLOWED_DOMAINS) return@synchronized null
        val record = runCatching { readState()[peer.deviceId] }.getOrNull()
            ?: return@synchronized null
        val trusted = record.device
        if (record.expiresAtEpochSeconds <= nowSeconds() ||
            trusted.signingKeyId != peer.signingKeyId ||
            !trusted.signingPublicKey.contentEquals(peer.signingPublicKey) ||
            trusted.protocolVersion != peer.protocolVersion ||
            !trusted.keyAgreementPublicKey.contentEquals(peer.keyAgreementPublicKey) ||
            permission !in record.permissions || domain !in record.allowedDomains) {
            return@synchronized null
        }
        operation()
    }

    private fun readState(): MutableMap<String, TrustedPeerRecord> {
        val base = file.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        if (!base.exists() && !backup.exists()) {
            require(existingKey() == null) { "Registre de confiance absent alors que sa clé Keystore existe." }
            return linkedMapOf()
        }
        require((!base.exists() || base.isFile) && !Files.isSymbolicLink(base.toPath()) &&
            (!backup.exists() || backup.isFile) && !Files.isSymbolicLink(backup.toPath())) {
            "Fichier de confiance non sûr."
        }
        val encrypted = file.readFully()
        require(encrypted.size in (MAGIC_V2.size + NONCE_BYTES + TAG_BYTES + 4)..MAX_FILE_BYTES)
        val input = ByteArrayInputStream(encrypted)
        val header = ByteArray(MAGIC_V2.size).also { require(input.read(it) == it.size) }
        require(header.contentEquals(MAGIC_V1) || header.contentEquals(MAGIC_V2))
        val nonce = ByteArray(NONCE_BYTES).also { require(input.read(it) == it.size) }
        val clear = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, existingKey() ?: throw IllegalStateException("Clé du registre de confiance absente."), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(header)
            doFinal(input.readBytes())
        }
        try {
            val data = DataInputStream(ByteArrayInputStream(clear))
            val count = data.readInt()
            require(count in 0..MAX_PEERS)
            val result = linkedMapOf<String, TrustedPeerRecord>()
            val keyIds = mutableSetOf<String>()
            val revocationVersions = mutableSetOf<Long>()
            repeat(count) {
                val deviceId = readString(data, 80)
                val displayName = readString(data, 320)
                val keyId = readString(data, 64)
                val signingKey = readBytes(data, 512)
                val protocolVersion = data.readInt()
                val agreementKey = readBytes(data, 256, allowEmpty = true)
                val pinnedAt = data.readLong()
                val expiresAt = data.readLong()
                val permissionCount = data.readInt()
                require(permissionCount in 0..ALLOWED_PERMISSIONS.size)
                val permissionList = List(permissionCount) { readString(data, 32) }
                val permissions = permissionList.toSet()
                require(permissions.size == permissionCount)
                val domainCount = data.readInt()
                require(domainCount in 0..ALLOWED_DOMAINS.size)
                val domainList = List(domainCount) { readString(data, 32) }
                val domains = domainList.toSet()
                require(domains.size == domainCount)
                require(permissions.all { it in ALLOWED_PERMISSIONS })
                require(domains.all { it in ALLOWED_DOMAINS })
                val device = OrionFederatedDevice(
                    deviceId, displayName, keyId, signingKey, protocolVersion, agreementKey
                )
                require(device.isValid() && pinnedAt > 0L && (expiresAt > pinnedAt || expiresAt == REVOKED_TOMBSTONE))
                require(deviceId !in result && keyIds.add(keyId))
                val hasRevocation = if (header.contentEquals(MAGIC_V2)) data.readBoolean() else false
                val eventId = if (hasRevocation) readString(data, 36) else null
                val fingerprint = if (hasRevocation) readString(data, 64) else null
                val registryVersion = if (hasRevocation) data.readLong() else 0L
                require((eventId == null && fingerprint == null && registryVersion == 0L) ||
                    (eventId != null && UUID_PATTERN.matches(eventId) &&
                     fingerprint != null && HASH_PATTERN.matches(fingerprint) && registryVersion > 0L))
                require(if (hasRevocation) {
                    expiresAt == REVOKED_TOMBSTONE && permissions.isEmpty() && domains.isEmpty() &&
                        revocationVersions.add(registryVersion)
                } else {
                    eventId == null && fingerprint == null && registryVersion == 0L &&
                        (expiresAt == REVOKED_TOMBSTONE || expiresAt > pinnedAt) &&
                        (expiresAt != REVOKED_TOMBSTONE || (permissions.isEmpty() && domains.isEmpty()))
                })
                result[deviceId] = TrustedPeerRecord(
                    device, pinnedAt, expiresAt, permissions, domains,
                    eventId, fingerprint, registryVersion
                )
            }
            require(data.available() == 0)
            return result
        } finally {
            clear.fill(0)
        }
    }

    private fun writeState(state: Map<String, TrustedPeerRecord>) {
        require(state.size <= MAX_PEERS)
        val clearOutput = ByteArrayOutputStream()
        DataOutputStream(clearOutput).use { data ->
            data.writeInt(state.size)
            state.toSortedMap().values.forEach { record ->
                val device = record.device
                require(device.isValid())
                writeString(data, device.deviceId, 80)
                writeString(data, device.displayName, 320)
                writeString(data, device.signingKeyId, 64)
                writeBytes(data, device.signingPublicKey, 512)
                data.writeInt(device.protocolVersion)
                writeBytes(data, device.keyAgreementPublicKey, 256, allowEmpty = true)
                data.writeLong(record.pinnedAtEpochSeconds)
                data.writeLong(record.expiresAtEpochSeconds)
                val permissions = record.permissions.sorted()
                require(permissions.all { it in ALLOWED_PERMISSIONS })
                data.writeInt(permissions.size)
                permissions.forEach { writeString(data, it, 32) }
                val domains = record.allowedDomains.sorted()
                require(domains.all { it in ALLOWED_DOMAINS })
                data.writeInt(domains.size)
                domains.forEach { writeString(data, it, 32) }
                val hasRevocation = record.revocationEventId != null
                require((record.revocationFingerprint != null) == hasRevocation &&
                    ((record.revocationRegistryVersion > 0L) == hasRevocation))
                if (hasRevocation) {
                    require(record.expiresAtEpochSeconds == REVOKED_TOMBSTONE &&
                        record.permissions.isEmpty() && record.allowedDomains.isEmpty() &&
                        UUID_PATTERN.matches(requireNotNull(record.revocationEventId)) &&
                        HASH_PATTERN.matches(requireNotNull(record.revocationFingerprint)))
                } else {
                    require(record.revocationRegistryVersion == 0L)
                }
                data.writeBoolean(hasRevocation)
                if (hasRevocation) {
                    writeString(data, requireNotNull(record.revocationEventId), 36)
                    writeString(data, requireNotNull(record.revocationFingerprint), 64)
                    data.writeLong(record.revocationRegistryVersion)
                }
            }
        }
        val clear = clearOutput.toByteArray()
        require(clear.size <= MAX_FILE_BYTES)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
            cipher.updateAAD(MAGIC_V2)
            val ciphertext = cipher.doFinal(clear)
            val stream = file.startWrite()
            try {
                stream.write(MAGIC_V2)
                stream.write(nonce)
                stream.write(ciphertext)
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
        } finally {
            clear.fill(0)
        }
    }

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return store.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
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

    private fun readString(input: DataInputStream, maxBytes: Int): String {
        val size = input.readUnsignedShort()
        require(size in 1..maxBytes)
        val bytes = ByteArray(size).also(input::readFully)
        val value = String(bytes, StandardCharsets.UTF_8)
        require(value.toByteArray(StandardCharsets.UTF_8).contentEquals(bytes))
        return value
    }

    private fun writeString(output: DataOutputStream, value: String, maxBytes: Int) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        require(bytes.isNotEmpty() && bytes.size <= maxBytes)
        output.writeShort(bytes.size)
        output.write(bytes)
    }

    private fun readBytes(input: DataInputStream, maxBytes: Int, allowEmpty: Boolean = false): ByteArray {
        val size = input.readUnsignedShort()
        require(if (allowEmpty) size in 0..maxBytes else size in 1..maxBytes)
        return ByteArray(size).also(input::readFully)
    }

    private fun writeBytes(output: DataOutputStream, value: ByteArray, maxBytes: Int, allowEmpty: Boolean = false) {
        require((allowEmpty || value.isNotEmpty()) && value.size <= maxBytes)
        output.writeShort(value.size)
        output.write(value)
    }

    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000L

    companion object {
        private val PROCESS_LOCK = Any()
        private val random = SecureRandom()
        private val MAGIC_V1 = "ORION-PEER-TRUST-V1".toByteArray(StandardCharsets.US_ASCII)
        private val MAGIC_V2 = "ORION-PEER-TRUST-V2".toByteArray(StandardCharsets.US_ASCII)
        private val UUID_PATTERN = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val HASH_PATTERN = Regex("[a-f0-9]{64}")
        private val DEVICE_ID = Regex("[A-Za-z0-9._-]{8,80}")
        private val ALLOWED_PERMISSIONS = setOf("sync:read", "sync:write")
        private val ALLOWED_DOMAINS = setOf("KNOWLEDGE", "DOCUMENT", "TASK")
        private const val FILE_NAME = "orion-peer-trust.enc"
        private const val KEY_ALIAS = "orion.peer-trust.aes256.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private const val MAX_PEERS = 256
        private const val MIN_AUTHORIZATION_TTL_SECONDS = 60L
        private const val DEFAULT_AUTHORIZATION_TTL_SECONDS = 90L * 24L * 60L * 60L
        private const val MAX_AUTHORIZATION_TTL_SECONDS = 365L * 24L * 60L * 60L
        private const val MAX_FILE_BYTES = 512 * 1024
        private const val REVOKED_TOMBSTONE = 0L
    }
}

data class TrustedPeerRecord(
    val device: OrionFederatedDevice,
    val pinnedAtEpochSeconds: Long,
    val expiresAtEpochSeconds: Long,
    val permissions: Set<String>,
    val allowedDomains: Set<String>,
    val revocationEventId: String? = null,
    val revocationFingerprint: String? = null,
    val revocationRegistryVersion: Long = 0L
)
