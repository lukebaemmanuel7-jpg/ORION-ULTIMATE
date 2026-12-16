package com.orion.assistant.core

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.KeyStore

/**
 * Concrete, idempotent local federation-retirement backend.
 *
 * Only the explicitly enumerated federation-owned files and Keystore aliases
 * are touched. The retirement journal and durable federation gate are retained.
 * Personal conversations, CORE memory, tasks and documents are never traversed.
 */
internal class AndroidOrionIdentityRetirementBackend(
    context: Context,
    private val identity: AndroidOrionFederationIdentityService
) : OrionIdentityRetirementBackend {
    private val noBackup = context.applicationContext.noBackupFilesDir

    override fun blockFederation(): Boolean = identity.blockFederationForRetirement()

    override fun awaitFederationIdle(): Boolean =
        identity.awaitFederationIdleForRetirement()

    override fun removeIdentityKeys(deviceId: String): Boolean =
        identity.deleteIdentityKeyMaterial(deviceId)

    override fun removeDeviceIdAndBackup(deviceId: String): Boolean =
        identity.deleteDeviceIdForRetirement(deviceId)

    override fun removeFederationStores(): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        runCatching {
        require(identity.isFederationBlockedForRetirement()) { "Fédération non verrouillée." }
        deleteDedicatedDirectory(File(noBackup, SYNC_OUTBOX_DIRECTORY))

        val files = (FEDERATION_FILES.map { File(noBackup, it) } + authorityAnchorFiles()).distinctBy { it.absolutePath }
        files.forEach(::deleteAtomicFiles)

        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (FEDERATION_AES_ALIASES + authorityAnchorAliases(keyStore)).distinct().forEach { alias ->
            if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
        }
        FEDERATION_AES_ALIASES.none { keyStore.containsAlias(it) } &&
            authorityAnchorAliases(keyStore).isEmpty() &&
            files.all(::absentWithBackup) &&
            !entryExists(File(noBackup, SYNC_OUTBOX_DIRECTORY))
        }.getOrDefault(false)
    }

    override fun verifyNoFederationIdentity(deviceId: String): Boolean =
        synchronized(OrionFederationProcessLock.LOCK) { runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        !identity.hasIdentityKeyMaterial(deviceId) &&
            identity.existingDeviceId() == null &&
            FEDERATION_FILES.all { absentWithBackup(File(noBackup, it)) } &&
            authorityAnchorFiles().isEmpty() &&
            !entryExists(File(noBackup, SYNC_OUTBOX_DIRECTORY)) &&
            FEDERATION_AES_ALIASES.none { keyStore.containsAlias(it) } &&
            authorityAnchorAliases(keyStore).isEmpty() &&
            identity.isFederationBlockedForRetirement()
        }.getOrDefault(false)
    }

    private fun authorityAnchorFiles(): List<File> {
        val entries = requireNotNull(noBackup.listFiles()) {
            "Inventaire du stockage fédéré inaccessible."
        }
        return entries.filter {
            it.name.startsWith(AUTHORITY_ANCHOR_FILE_PREFIX) &&
                (it.name.endsWith(".enc") || it.name.endsWith(".enc.bak") || it.name.endsWith(".enc.new"))
        }.map { entry ->
            val baseName = entry.name.removeSuffix(".bak").removeSuffix(".new")
            File(noBackup, baseName)
        }.distinctBy { it.absolutePath }
    }

    private fun authorityAnchorAliases(keyStore: KeyStore): List<String> {
        val aliases = keyStore.aliases()
        val result = mutableListOf<String>()
        while (aliases.hasMoreElements()) {
            val alias = aliases.nextElement()
            if (alias.startsWith(AUTHORITY_ANCHOR_ALIAS_PREFIX) &&
                alias.endsWith(AUTHORITY_ANCHOR_ALIAS_SUFFIX)) result += alias
        }
        return result
    }

    private fun deleteAtomicFiles(base: File) {
        listOf(
            base,
            File(base.absolutePath + ".bak"),
            File(base.absolutePath + ".new")
        ).forEach { file ->
            if (entryExists(file)) {
                require(Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    "Refus de supprimer un chemin fédéré non sûr: ${file.name}"
                }
                require(file.delete() || !entryExists(file)) {
                    "Suppression impossible: ${file.name}"
                }
            }
        }
    }

    private fun absentWithBackup(base: File): Boolean =
        !entryExists(base) &&
            !entryExists(File(base.absolutePath + ".bak")) &&
            !entryExists(File(base.absolutePath + ".new"))

    /** Includes dangling symlinks; File.exists() alone follows links and misses them. */
    private fun entryExists(file: File): Boolean =
        Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    private fun deleteDedicatedDirectory(directory: File) {
        if (!entryExists(directory)) return
        require(Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            "Répertoire de synchronisation non sûr."
        }
        directory.listFiles()?.forEach { child ->
            require(Files.isRegularFile(child.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                "Entrée inattendue dans le répertoire de synchronisation."
            }
            require(child.delete() || !entryExists(child)) {
                "Suppression du payload impossible."
            }
        }
        require(directory.delete() || !entryExists(directory)) {
            "Impossible de supprimer le répertoire de synchronisation."
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val SYNC_OUTBOX_DIRECTORY = "orion-sync-outbox"
        private const val AUTHORITY_ANCHOR_FILE_PREFIX = "orion-authority-anchor-"
        private const val AUTHORITY_ANCHOR_ALIAS_PREFIX = "orion.authority-anchor."
        private const val AUTHORITY_ANCHOR_ALIAS_SUFFIX = ".aes256.v1"
        private val FEDERATION_FILES = listOf(
            "orion-peer-trust.enc",
            "orion-sync-journal.enc",
            "orion-federation-revocation-outbox.enc",
            "orion-federation-revocation-ack-archive.enc",
            "orion-sync-peer-replay-index.enc",
            "orion-sync-ack-replay.enc",
            "orion-sync-replay.enc",
            "orion-authority-anchor-default.enc"
        )
        private val FEDERATION_AES_ALIASES = listOf(
            "orion.peer-trust.aes256.v1",
            "orion.sync-journal.aes256.v1",
            "orion.sync-outbox.aes256.v1",
            "orion.federation-revocation-outbox.aes256.v1",
            "orion.sync.peer-replay-index.aes256.v1",
            "orion.sync.ack-replay.aes256.v1",
            "orion.sync.replay.aes256.v1",
            "orion.authority-anchor.default.aes256.v1"
        )
    }
}
