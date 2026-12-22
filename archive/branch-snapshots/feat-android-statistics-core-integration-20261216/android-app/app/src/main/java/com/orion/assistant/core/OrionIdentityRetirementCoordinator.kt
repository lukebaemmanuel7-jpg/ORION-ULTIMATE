package com.orion.assistant.core

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption

enum class OrionIdentityRetirementStage {
    PREPARING, FEDERATION_BLOCKED, IDLE_CONFIRMED, KEYS_REMOVED,
    DEVICE_ID_REMOVED, FEDERATION_STORES_REMOVED, VERIFIED, INCOMPLETE
}

data class OrionIdentityRetirementState(
    val transactionId: String,
    val deviceId: String,
    val stage: OrionIdentityRetirementStage,
    val updatedAtEpochMillis: Long
)

/**
 * Durable, resumable transaction coordinator. The backend is deliberately injected:
 * production wiring must provide idempotent operations for every identity-owned store.
 * Personal conversations, memory, tasks and documents are outside this contract.
 */
interface OrionIdentityRetirementBackend {
    fun blockFederation(): Boolean
    fun awaitFederationIdle(): Boolean
    fun removeIdentityKeys(deviceId: String): Boolean
    fun removeDeviceIdAndBackup(deviceId: String): Boolean
    fun removeFederationStores(): Boolean
    fun verifyNoFederationIdentity(deviceId: String): Boolean
}

class OrionIdentityRetirementCoordinator(
    context: Context,
    private val backend: OrionIdentityRetirementBackend
) {
    private val journal = AtomicFile(File(context.applicationContext.noBackupFilesDir, JOURNAL_FILE))

    fun current(): OrionIdentityRetirementState? =
        synchronized(OrionFederationProcessLock.LOCK) { readState() }

    /**
     * The durable gate is committed BEFORE the transaction journal. A crash in
     * between may require manual recovery, but can never leave federation open
     * with a pending retirement intent.
     */
    fun retire(deviceId: String, typedConfirmation: String): OrionIdentityRetirementState =
        synchronized(OrionFederationProcessLock.LOCK) {
            require(typedConfirmation == CONFIRMATION) { "Confirmation exacte requise." }
            require(deviceId.matches(Regex("[A-Za-z0-9._-]{8,80}"))) { "Identifiant invalide." }
            val existing = readState()

            // Reassert the fail-closed boundary before any journal mutation or
            // destructive step, including retries and already-verified calls.
            check(backend.blockFederation()) {
                "Impossible de confirmer le verrouillage fédéré; aucune suppression ne sera exécutée."
            }

            if (existing != null && existing.stage == OrionIdentityRetirementStage.VERIFIED &&
                existing.deviceId == deviceId) return@synchronized existing
            if (existing != null && existing.stage != OrionIdentityRetirementStage.VERIFIED) {
                require(existing.deviceId == deviceId) { "Une autre transaction est déjà en cours." }
                return@synchronized resume(existing)
            }

            val state = OrionIdentityRetirementState(
                transactionId = java.util.UUID.randomUUID().toString(),
                deviceId = deviceId,
                stage = OrionIdentityRetirementStage.FEDERATION_BLOCKED,
                updatedAtEpochMillis = System.currentTimeMillis()
            )
            writeState(state)
            resume(state)
        }

    /** Reassert the gate before resuming after process death. */
    fun resumePending(): OrionIdentityRetirementState? =
        synchronized(OrionFederationProcessLock.LOCK) {
            val state = readState() ?: return@synchronized null
            check(backend.blockFederation()) {
                "Impossible de confirmer le verrouillage fédéré; reprise suspendue."
            }
            if (state.stage == OrionIdentityRetirementStage.VERIFIED) return@synchronized state
            resume(state)
        }

    private fun resume(initial: OrionIdentityRetirementState): OrionIdentityRetirementState {
        // Callers reassert the durable gate before entering resume(). INCOMPLETE
        // therefore resumes at FEDERATION_BLOCKED, never at a state that could
        // permit federation to reopen between process death and recovery.
        var state = if (initial.stage == OrionIdentityRetirementStage.INCOMPLETE) {
            initial.copy(
                stage = OrionIdentityRetirementStage.FEDERATION_BLOCKED,
                updatedAtEpochMillis = System.currentTimeMillis()
            ).also(::writeState)
        } else initial
        fun advance(stage: OrionIdentityRetirementStage, operation: () -> Boolean) {
            if (!operation()) {
                state = state.copy(stage = OrionIdentityRetirementStage.INCOMPLETE,
                    updatedAtEpochMillis = System.currentTimeMillis())
                writeState(state)
                throw IllegalStateException("Retrait incomplet; fédération à maintenir bloquée.")
            }
            state = state.copy(stage = stage, updatedAtEpochMillis = System.currentTimeMillis())
            writeState(state)
        }
        try {
            if (state.stage.ordinal < OrionIdentityRetirementStage.FEDERATION_BLOCKED.ordinal)
                advance(OrionIdentityRetirementStage.FEDERATION_BLOCKED, backend::blockFederation)
            if (state.stage.ordinal < OrionIdentityRetirementStage.IDLE_CONFIRMED.ordinal)
                advance(OrionIdentityRetirementStage.IDLE_CONFIRMED, backend::awaitFederationIdle)
            if (state.stage.ordinal < OrionIdentityRetirementStage.KEYS_REMOVED.ordinal)
                advance(OrionIdentityRetirementStage.KEYS_REMOVED) { backend.removeIdentityKeys(state.deviceId) }
            if (state.stage.ordinal < OrionIdentityRetirementStage.DEVICE_ID_REMOVED.ordinal)
                advance(OrionIdentityRetirementStage.DEVICE_ID_REMOVED) { backend.removeDeviceIdAndBackup(state.deviceId) }
            if (state.stage.ordinal < OrionIdentityRetirementStage.FEDERATION_STORES_REMOVED.ordinal)
                advance(OrionIdentityRetirementStage.FEDERATION_STORES_REMOVED, backend::removeFederationStores)
            if (state.stage.ordinal < OrionIdentityRetirementStage.VERIFIED.ordinal)
                advance(OrionIdentityRetirementStage.VERIFIED) { backend.verifyNoFederationIdentity(state.deviceId) }
            return state
        } catch (failure: Exception) {
            if (state.stage != OrionIdentityRetirementStage.INCOMPLETE) {
                state = state.copy(stage = OrionIdentityRetirementStage.INCOMPLETE,
                    updatedAtEpochMillis = System.currentTimeMillis())
                writeState(state)
            }
            throw failure
        }
    }

    private fun readState(): OrionIdentityRetirementState? {
        val base = journal.baseFile
        val backup = File(base.absolutePath + ".bak")
        val pending = File(base.absolutePath + ".new")
        // AtomicFile's temporary write is evidence of an interrupted transaction.
        // Never interpret a lone .new file as "no retirement": that could reopen
        // federation after a crash between journal creation and the durable gate.
        return try {
            val baseExists = Files.exists(base.toPath(), LinkOption.NOFOLLOW_LINKS)
            val backupExists = Files.exists(backup.toPath(), LinkOption.NOFOLLOW_LINKS)
            require(!Files.exists(pending.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                "Écriture du journal de retrait interrompue."
            }
            if (!baseExists && !backupExists) return null
            require((!baseExists || Files.isRegularFile(base.toPath(), LinkOption.NOFOLLOW_LINKS)) &&
                (!backupExists || Files.isRegularFile(backup.toPath(), LinkOption.NOFOLLOW_LINKS))) {
                "Chemin du journal de retrait non sûr."
            }
            DataInputStream(journal.openRead()).use { input ->
                val magic = ByteArray(MAGIC.size).also(input::readFully)
                require(magic.contentEquals(MAGIC)) { "Journal de retrait invalide." }
                val tx = input.readUTF()
                val device = input.readUTF()
                val stage = OrionIdentityRetirementStage.valueOf(input.readUTF())
                val updated = input.readLong()
                require(input.available() == 0) { "Journal de retrait corrompu." }
                require(tx.matches(Regex("[0-9a-fA-F-]{36}"))) { "Transaction de retrait invalide." }
                require(device.matches(Regex("[A-Za-z0-9._-]{8,80}"))) { "Identité de retrait invalide." }
                OrionIdentityRetirementState(tx, device, stage, updated)
            }
        } catch (failure: Exception) {
            // A damaged journal must never make federation appear open again.
            // Persist the independent fail-closed gate before surfacing recovery.
            val blocked = runCatching { backend.blockFederation() }.getOrDefault(false)
            throw IllegalStateException(
                if (blocked) "Journal de retrait illisible; fédération verrouillée. Reprise manuelle requise."
                else "Journal de retrait illisible et verrouillage fédéré non confirmé. Ne pas utiliser la fédération.",
                failure
            )
        }
    }

    private fun writeState(state: OrionIdentityRetirementState) {
        val stream = journal.startWrite()
        try {
            val output = DataOutputStream(stream)
            output.write(MAGIC)
            output.writeUTF(state.transactionId)
            output.writeUTF(state.deviceId)
            output.writeUTF(state.stage.name)
            output.writeLong(state.updatedAtEpochMillis)
            output.flush()
            stream.fd.sync()
            journal.finishWrite(stream)
        } catch (failure: Exception) {
            journal.failWrite(stream)
            throw failure
        }
    }

    companion object {
        const val CONFIRMATION = "RETIRER L'IDENTITÉ FÉDÉRÉE ORION"
        private const val JOURNAL_FILE = "orion-identity-retirement.txn"
        private val MAGIC = "ORION-IDENTITY-RETIREMENT-V1".toByteArray(StandardCharsets.US_ASCII)
    }
}
