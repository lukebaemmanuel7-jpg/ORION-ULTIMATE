package com.orion.assistant.core

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.UUID
import java.time.Instant

/**
 * Application-scoped identity facade for ORION CORE.
 *
 * Device ID is non-secret metadata persisted in noBackupFilesDir. Private
 * signing/ECDH keys remain exclusively inside Android Keystore. Nothing is
 * generated until a pairing/identity operation explicitly calls this service.
 */
class AndroidOrionFederationIdentityService(context: Context) {
    private val appContext = context.applicationContext
    private val federationGate = AndroidOrionFederationGate(appContext)
    private val deviceIdFile = AtomicFile(File(appContext.noBackupFilesDir, DEVICE_ID_FILE))
    private val keyStore = AndroidKeystoreFederationKeyStore(appContext)
    private val peerTrustStore = AndroidKeystorePeerTrustStore(appContext)
    private val durableSyncJournal by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OrionSyncJournal(AndroidKeystoreSyncJournalStore(appContext))
    }
    private val durableSyncOutbox by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OrionSyncOutbox(durableSyncJournal, AndroidKeystoreSyncOutboxPayloadStore(appContext))
    }
    private val durableFederationRevocationOutbox by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OrionFederationRevocationOutbox(AndroidKeystoreFederationRevocationOutboxStore(appContext))
    }

    fun loadOrCreateIdentity(displayName: String): OrionFederatedDevice =
        synchronized(PROCESS_LOCK) {
            federationGate.requireOpen()
            // Check platform support before writing even the non-secret device ID.
            // Otherwise Android 8–11 would retain an ID without usable key material,
            // and later starts would misclassify that partial state as an existing identity.
            check(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                "La fédération cryptographique ORION exige Android 12 ou ultérieur; aucune identité n'a été créée."
            }
            val identityAlreadyExisted = hasExistingIdentityFile()
            val deviceId = loadOrCreateDeviceId()
            if (identityAlreadyExisted) {
                keyStore.loadIdentity(deviceId, displayName)
            } else {
                keyStore.createOrLoadIdentity(deviceId, displayName)
            }
        }

    fun signer(identity: OrionFederatedDevice): (ByteArray) -> ByteArray {
        return synchronized(PROCESS_LOCK) {
            federationGate.requireOpen()
            require(identity.isValid() && identity.protocolVersion == 2)
            val pinned = keyStore.loadIdentity(identity.deviceId, identity.displayName)
            require(
                identity.signingKeyId == pinned.signingKeyId &&
                    identity.signingPublicKey.contentEquals(pinned.signingPublicKey) &&
                    identity.keyAgreementPublicKey.contentEquals(pinned.keyAgreementPublicKey)
            ) { "L'identité de signature ne correspond pas aux clés Android Keystore locales." }
            val sign: (ByteArray) -> ByteArray = { message ->
                synchronized(PROCESS_LOCK) {
                    // Serialize an already-issued signer with retirement. Once the
                    // retirement gate is committed under PROCESS_LOCK, no later
                    // signature can cross this facade boundary.
                    federationGate.requireOpen()
                    keyStore.sign(identity.deviceId, message)
                }
            }
            sign
        }
    }

    fun signatureVerifier(): OrionSignatureVerifier {
        federationGate.requireOpen()
        val delegate = keyStore.signatureVerifier()
        return OrionSignatureVerifier { device, message, signature ->
            synchronized(PROCESS_LOCK) {
                runCatching {
                    federationGate.requireOpen()
                    delegate.verify(device, message, signature)
                }.getOrDefault(false)
            }
        }
    }

    fun peerTrustStore(): AndroidKeystorePeerTrustStore {
        federationGate.requireOpen()
        return peerTrustStore
    }

    /** Internal retirement hook: persists the local fail-closed federation gate. */
    internal fun blockFederationForRetirement(): Boolean = synchronized(PROCESS_LOCK) {
        // The same process lock guards facade operations and previously-issued
        // signer/verifier closures. Persisting the gate while holding it gives
        // retirement a linearization point: operations already inside finish
        // first; operations arriving afterwards observe the durable block.
        federationGate.block()
    }

    /** Android-owned monotonic manifest anchor; root pinning still requires explicit approval. */
    fun authorityManifestAnchor(): AndroidKeystoreAuthorityManifestAnchor =
        AndroidKeystoreAuthorityManifestAnchor(appContext)


    /** Verify a federation revocation against an active pinned issuer, then atomically
     * persist its tombstone and replay marker in the encrypted peer trust registry. */
    fun applyFederationRevocation(
        event: OrionFederationRevocation,
        issuerHasRevocationAuthority: (OrionFederatedDevice) -> Boolean
    ): OrionRevocationApplyResult {
        if (runCatching { federationGate.requireOpen() }.isFailure) return OrionRevocationApplyResult.REJECTED
        val applied = peerTrustStore.verifyAndApplyFederationRevocation(
            event, signatureVerifier(), issuerHasRevocationAuthority
        )
        if (applied != OrionRevocationApplyResult.APPLIED &&
            applied != OrionRevocationApplyResult.ALREADY_APPLIED) return applied

        // The encrypted trust tombstone is already durable. Cleanup is retryable:
        // an exact event replay re-enters cleanup without restoring authorization.
        if (!cleanupRevokedPeer(event.targetDeviceId)) {
            return OrionRevocationApplyResult.STORAGE_FAILURE
        }
        return applied
    }

    /**
     * Local, explicitly approved revocation through the application facade.
     * The tombstone commits before cleanup; STORAGE_FAILURE never restores trust.
     */
    fun revokePeer(
        deviceId: String,
        explicitlyApproved: Boolean
    ): OrionRevocationApplyResult {
        if (runCatching { federationGate.requireOpen() }.isFailure) return OrionRevocationApplyResult.REJECTED
        if (!explicitlyApproved) return OrionRevocationApplyResult.REJECTED
        val wasAlreadyRevoked = runCatching {
            peerTrustStore.listTrustedPeers().singleOrNull {
                it.device.deviceId == deviceId
            }?.expiresAtEpochSeconds == 0L
        }.getOrDefault(false)
        val revokedNow = if (wasAlreadyRevoked) false else
            runCatching { peerTrustStore.revoke(deviceId, explicitlyApproved = true) }
                .getOrDefault(false)
        if (!wasAlreadyRevoked && !revokedNow) return OrionRevocationApplyResult.REJECTED
        return cleanupRevokedPeer(deviceId).let { cleaned ->
            if (cleaned) {
                if (wasAlreadyRevoked) OrionRevocationApplyResult.ALREADY_APPLIED
                else OrionRevocationApplyResult.APPLIED
            } else OrionRevocationApplyResult.STORAGE_FAILURE
        }
    }

    /** Retry disk cleanup only when a permanent trust tombstone already exists. */
    fun retryRevokedPeerCleanup(deviceId: String): Boolean {
        if (runCatching { federationGate.requireOpen() }.isFailure) return false
        val tombstoned = runCatching {
            peerTrustStore.listTrustedPeers().singleOrNull {
                it.device.deviceId == deviceId
            }?.expiresAtEpochSeconds == 0L
        }.getOrDefault(false)
        return tombstoned && cleanupRevokedPeer(deviceId)
    }

    private fun cleanupRevokedPeer(deviceId: String): Boolean = runCatching {
        val cleanup = durableSyncOutbox.purgeRevokedPeer(deviceId)
        cleanup.result == OrionSyncJournalResult.OK &&
            AndroidOrionSyncAckVerifier(appContext, this)
                .invalidatePeer(deviceId, cleanup.invalidatedSessionIds)
    }.getOrDefault(false)

    /**
     * Create a signed revocation envelope for an explicitly approved target.
     * The caller must persist/retry delivery; this method never sends it implicitly.
     */
    fun createFederationRevocationEnvelope(
        targetDeviceId: String,
        targetSigningKeyId: String,
        nextRegistryVersion: Long,
        explicitlyApproved: Boolean,
        issuedAtEpochSeconds: Long = Instant.now().epochSecond
    ): ByteArray = synchronized(PROCESS_LOCK) {
        federationGate.requireOpen()
        require(explicitlyApproved) { "Une approbation explicite est requise pour révoquer un pair." }
        require(targetDeviceId.matches(Regex("[A-Za-z0-9._-]{8,80}")))
        require(targetSigningKeyId.matches(Regex("[a-f0-9]{64}")))
        require(nextRegistryVersion > 0L && issuedAtEpochSeconds > 0L)
        val target = peerTrustStore.listTrustedPeers().singleOrNull {
            it.device.deviceId == targetDeviceId &&
                it.device.signingKeyId == targetSigningKeyId &&
                it.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L
        } ?: throw SecurityException("La cible ne correspond pas à un pair actuellement approuvé.")
        val local = existingIdentity()
            ?: throw IllegalStateException("Identité fédérée locale absente.")
        val unsigned = OrionFederationRevocation(
            issuer = local,
            targetDeviceId = targetDeviceId,
            targetSigningKeyId = targetSigningKeyId,
            eventId = UUID.randomUUID().toString(),
            registryVersion = nextRegistryVersion,
            issuedAtEpochSeconds = issuedAtEpochSeconds,
            signature = ByteArray(64)
        )
        val signature = keyStore.sign(local.deviceId, unsigned.signingPayload())
        OrionFederationRevocationJsonCodec.encode(unsigned.copy(signature = signature))
    }

    /** Application-scoped durable outbox backed by an encrypted Android Keystore store. */
    fun syncJournal(): OrionSyncJournal {
        federationGate.requireOpen()
        return durableSyncJournal
    }

    /** Application-scoped ACK verifier with pinned identity, scoped consent and durable replay checks. */
    fun syncAckVerifier(): OrionSyncAckVerifier {
        federationGate.requireOpen()
        return AndroidOrionSyncAckVerifier(appContext, this)
    }

    /** Verifies signed Termux revocation ACKs against pinned peer identity and durable replay state. */
    fun federationRevocationAckVerifier(): AndroidOrionFederationRevocationAckVerifier {
        federationGate.requireOpen()
        return AndroidOrionFederationRevocationAckVerifier(appContext, this)
    }

    /** Dedicated encrypted outbox for explicitly approved signed peer-revocation events. */
    fun federationRevocationOutbox(): OrionFederationRevocationOutbox {
        federationGate.requireOpen()
        return durableFederationRevocationOutbox
    }

    /** Persist an approved event without sending it or creating any new identity material. */
    fun enqueueFederationRevocation(
        rawEvent: ByteArray,
        expectedResponder: OrionFederatedDevice,
        explicitlyApproved: Boolean,
        nowEpochSeconds: Long = Instant.now().epochSecond
    ): OrionFederationRevocationOutboxResult {
        federationGate.requireOpen()
        val local = existingIdentity()
            ?: return OrionFederationRevocationOutboxResult.INVALID
        val event = runCatching { OrionFederationRevocationJsonCodec.decode(rawEvent) }
            .getOrNull() ?: return OrionFederationRevocationOutboxResult.INVALID
        if (event.issuer.deviceId != local.deviceId ||
            event.issuer.signingKeyId != local.signingKeyId ||
            !signatureVerifier().verify(local, event.signingPayload(), event.signature)) {
            return OrionFederationRevocationOutboxResult.INVALID
        }
        val targetStillPinned = peerTrustStore.listTrustedPeers().any {
            it.device.deviceId == event.targetDeviceId &&
                it.device.signingKeyId == event.targetSigningKeyId &&
                it.expiresAtEpochSeconds > nowEpochSeconds
        }
        if (!targetStillPinned) return OrionFederationRevocationOutboxResult.INVALID
        val pinned = peerTrustStore.listTrustedPeers().singleOrNull {
            it.device.deviceId == expectedResponder.deviceId &&
                it.expiresAtEpochSeconds > nowEpochSeconds &&
                it.device.signingKeyId == expectedResponder.signingKeyId &&
                it.device.signingPublicKey.contentEquals(expectedResponder.signingPublicKey)
        }?.device ?: return OrionFederationRevocationOutboxResult.INVALID
        return durableFederationRevocationOutbox.enqueue(
            rawEvent, local, pinned, explicitlyApproved, nowEpochSeconds
        )
    }

    /** Build the CORE revocation delivery coordinator using this installation's pinned identity. */
    fun federationRevocationDeliveryCoordinator(
        transport: OrionFederationRevocationTransport
    ): OrionFederationRevocationDeliveryCoordinator {
        federationGate.requireOpen()
        val local = existingIdentity()
            ?: throw IllegalStateException("Identité fédérée locale absente.")
        return OrionFederationRevocationDeliveryCoordinator(
            outbox = durableFederationRevocationOutbox,
            transport = transport,
            ackVerifier = federationRevocationAckVerifier(),
            localDeviceId = local.deviceId
        )
    }

    /** Construct the durable payload/journal coordinator for the Android sync worker. */
    fun syncOutbox(): OrionSyncOutbox {
        federationGate.requireOpen()
        return durableSyncOutbox
    }

    fun createPairingInvitation(displayName: String): OrionPairingInvitation =
        OrionPairingInvitation.create(loadOrCreateIdentity(displayName), Instant.now())

    fun verifyAndPair(
        invitation: OrionPairingInvitation,
        challenge: OrionPairingChallenge,
        explicitlyApproved: Boolean
    ): OrionPairingResult {
        federationGate.requireOpen()
        return OrionPairingProtocol.verify(
        invitation = invitation,
        challenge = challenge,
        now = Instant.now(),
        verifier = signatureVerifier(),
        trustStore = peerTrustStore,
        explicitApproval = explicitlyApproved
        )
    }

    fun grantPeerSyncAccess(
        deviceId: String,
        signingKeyId: String,
        permissions: Set<String>,
        allowedDomains: Set<String>,
        explicitlyApproved: Boolean,
        authorizationTtlSeconds: Long = 90L * 24L * 60L * 60L
    ): Boolean {
        federationGate.requireOpen()
        return peerTrustStore.grantSyncAccess(
        deviceId, signingKeyId, permissions, allowedDomains, explicitlyApproved,
        authorizationTtlSeconds
        )
    }

    /**
     * Execute one bounded transport operation while holding the trust-registry
     * authorization lock, so revocation and consent changes are serialized with sends.
     */
    fun <T> withPeerAuthorizationForSync(
        peerIdentity: OrionFederatedDevice,
        permission: String,
        domain: String,
        operation: () -> T
    ): T? {
        federationGate.requireOpen()
        return peerTrustStore.withAuthorizedPeer(peerIdentity, permission, domain, operation)
    }

    /** Re-checks the pinned key material and scoped consent immediately before a sync operation. */
    fun isPeerAuthorizedForSync(
        peerIdentity: OrionFederatedDevice,
        permission: String,
        domain: String
    ): Boolean {
        if (runCatching { federationGate.requireOpen() }.isFailure) return false
        if (!peerIdentity.isValid() ||
            permission !in setOf("sync:read", "sync:write") ||
            domain !in setOf("KNOWLEDGE", "DOCUMENT", "TASK")) return false
        val pinned = runCatching {
            peerTrustStore.listTrustedPeers().singleOrNull {
                it.device.deviceId == peerIdentity.deviceId
            }
        }.getOrNull() ?: return false
        val trusted = pinned.device
        if (pinned.expiresAtEpochSeconds <= System.currentTimeMillis() / 1000L ||
            trusted.signingKeyId != peerIdentity.signingKeyId ||
            !trusted.signingPublicKey.contentEquals(peerIdentity.signingPublicKey) ||
            trusted.protocolVersion != peerIdentity.protocolVersion ||
            !trusted.keyAgreementPublicKey.contentEquals(peerIdentity.keyAgreementPublicKey)) {
            return false
        }
        return runCatching {
            peerTrustStore.isAuthorized(
                peerIdentity.deviceId, peerIdentity.signingKeyId, permission, domain
            )
        }.getOrDefault(false)
    }

    fun deriveSyncKey(
        localIdentity: OrionFederatedDevice,
        peerIdentity: OrionFederatedDevice,
        senderDeviceId: String,
        recipientDeviceId: String,
        keyVersion: Int
    ): ByteArray = synchronized(PROCESS_LOCK) {
        federationGate.requireOpen()
        require(localIdentity.isValid() && peerIdentity.isValid())
        require(localIdentity.deviceId != peerIdentity.deviceId)
        val localPinnedIdentity = keyStore.loadIdentity(
            localIdentity.deviceId, localIdentity.displayName
        )
        require(
            localPinnedIdentity.signingKeyId == localIdentity.signingKeyId &&
                localPinnedIdentity.signingPublicKey.contentEquals(localIdentity.signingPublicKey) &&
                localPinnedIdentity.keyAgreementPublicKey.contentEquals(localIdentity.keyAgreementPublicKey)
        ) {
            "L'identité locale ne correspond pas aux clés Android Keystore."
        }
        val now = System.currentTimeMillis() / 1000L
        val pinned = peerTrustStore.listTrustedPeers().singleOrNull {
            it.device.deviceId == peerIdentity.deviceId
        } ?: throw SecurityException("Le pair ORION n'est pas épinglé dans le registre de confiance.")
        require(pinned.expiresAtEpochSeconds > now) {
            "L'approbation du pair ORION a expiré."
        }
        val trustedIdentity = pinned.device
        require(
            trustedIdentity.signingKeyId == peerIdentity.signingKeyId &&
                trustedIdentity.signingPublicKey.contentEquals(peerIdentity.signingPublicKey) &&
                trustedIdentity.protocolVersion == peerIdentity.protocolVersion &&
                trustedIdentity.keyAgreementPublicKey.contentEquals(peerIdentity.keyAgreementPublicKey)
        ) {
            "L'identité cryptographique du pair diffère de celle qui a été approuvée."
        }
        keyStore.deriveSyncKey(
            localIdentity, trustedIdentity, senderDeviceId, recipientDeviceId, keyVersion
        )
    }

    fun signingKeyHardwareBacked(identity: OrionFederatedDevice): Boolean =
        synchronized(PROCESS_LOCK) {
            federationGate.requireOpen()
            keyStore.signingKeyHardwareBacked(identity.deviceId)
        }

    fun agreementKeyHardwareBacked(identity: OrionFederatedDevice): Boolean =
        synchronized(PROCESS_LOCK) {
            federationGate.requireOpen()
            keyStore.agreementKeyHardwareBacked(identity.deviceId)
        }

    /** Loads existing local identity keys without creating or rotating any identity material. */
    fun existingIdentity(): OrionFederatedDevice? = synchronized(PROCESS_LOCK) {
        runCatching {
            federationGate.requireOpen()
            val deviceId = existingDeviceId() ?: return@runCatching null
            keyStore.loadIdentity(deviceId, "ORION")
        }.getOrNull()
    }

    /** Keystore-only primitive; caller must journal and block federation before use. */
    internal fun deleteIdentityKeyMaterial(deviceId: String): Boolean =
        synchronized(PROCESS_LOCK) {
            require(DEVICE_ID.matches(deviceId))
            keyStore.deleteIdentityKeyMaterial(deviceId)
        }

    internal fun hasIdentityKeyMaterial(deviceId: String): Boolean =
        synchronized(PROCESS_LOCK) { keyStore.hasIdentityKeyMaterial(deviceId) }

    internal fun isFederationBlockedForRetirement(): Boolean =
        runCatching { federationGate.isBlocked() }.getOrDefault(false)

    /** Retirement-only barrier for facade operations serialized by PROCESS_LOCK. */
    internal fun awaitFederationIdleForRetirement(): Boolean = synchronized(PROCESS_LOCK) {
        runCatching { federationGate.isBlocked() }.getOrDefault(false)
    }

    /** Delete the device ID and AtomicFile backup only after federation is durably blocked. */
    internal fun deleteDeviceIdForRetirement(expectedDeviceId: String): Boolean =
        synchronized(PROCESS_LOCK) {
            require(DEVICE_ID.matches(expectedDeviceId))
            if (!federationGate.isBlocked()) return@synchronized false
            val current = runCatching { existingDeviceId() }.getOrNull()
            if (current != null && current != expectedDeviceId) return@synchronized false
            runCatching {
                val base = deviceIdFile.baseFile
                listOf(base, File(base.absolutePath + ".bak"), File(base.absolutePath + ".new"))
                    .forEach { file ->
                        if (Files.exists(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                            require(Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                                "Chemin d'identité fédérée non sûr pendant le retrait."
                            }
                            require(file.delete() ||
                                !Files.exists(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                                "Suppression du fichier d'identité fédérée impossible."
                            }
                        }
                    }
                !hasExistingIdentityFile()
            }.getOrDefault(false)
        }

    /** Supported entry point; destructive work still requires the exact confirmation phrase. */
    fun identityRetirementCoordinator(): OrionIdentityRetirementCoordinator =
        OrionIdentityRetirementCoordinator(
            appContext,
            AndroidOrionIdentityRetirementBackend(appContext, this)
        )

    /** Returns the provisioned local device ID without creating or rotating identity material. */
    fun existingDeviceId(): String? = synchronized(PROCESS_LOCK) {
        if (!hasExistingIdentityFile()) return@synchronized null
        val base = deviceIdFile.baseFile
        val backup = File(base.absolutePath + ".bak")
        require((!base.exists() || base.isFile) && !Files.isSymbolicLink(base.toPath()) &&
            (!backup.exists() || backup.isFile) && !Files.isSymbolicLink(backup.toPath())) {
            "Fichier d'identité ORION non sûr."
        }
        val value = deviceIdFile.openRead().bufferedReader(StandardCharsets.US_ASCII).use { it.readText() }
        require(DEVICE_ID.matches(value)) { "Identifiant local ORION invalide." }
        value
    }

    private fun hasExistingIdentityFile(): Boolean {
        val base = deviceIdFile.baseFile
        val backup = File(base.absolutePath + ".bak")
        val pending = File(base.absolutePath + ".new")
        // An interrupted AtomicFile write is not equivalent to an absent identity.
        // Treat it as existing so reads fail closed and identity creation cannot
        // silently mint a second device ID over recoverable state.
        if (Files.exists(pending.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw IllegalStateException("Écriture de l'identité fédérée interrompue; récupération requise.")
        }
        val baseExists = Files.exists(base.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
        val backupExists = Files.exists(backup.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
        require((!baseExists || Files.isRegularFile(base.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) &&
            (!backupExists || Files.isRegularFile(backup.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))) {
            "Fichier d'identité ORION non sûr."
        }
        return baseExists || backupExists
    }

    private fun loadOrCreateDeviceId(): String {
        val file = deviceIdFile.baseFile
        if (hasExistingIdentityFile()) {
            require(file.isFile && !Files.isSymbolicLink(file.toPath())) {
                "Fichier d'identité ORION non sûr."
            }
            val value = deviceIdFile.openRead().bufferedReader(StandardCharsets.US_ASCII).use { it.readText() }
            require(DEVICE_ID.matches(value)) { "Identifiant d'appareil persistant invalide; aucun remplacement automatique." }
            return value
        }
        val generated = "android-" + UUID.randomUUID().toString()
        val stream = deviceIdFile.startWrite()
        try {
            stream.write(generated.toByteArray(StandardCharsets.US_ASCII))
            stream.fd.sync()
            deviceIdFile.finishWrite(stream)
        } catch (failure: Exception) {
            deviceIdFile.failWrite(stream)
            throw failure
        }
        check(
            file.setReadable(false, false) &&
                file.setWritable(false, false) &&
                file.setReadable(true, true) &&
                file.setWritable(true, true)
        ) { "Impossible de protéger le fichier d'identité ORION." }
        return generated
    }

    companion object {
        private val PROCESS_LOCK = OrionFederationProcessLock.LOCK
        private const val DEVICE_ID_FILE = "orion-federation-device-id"
        private val DEVICE_ID = Regex("[A-Za-z0-9._-]{8,80}")
    }
}
