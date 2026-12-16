package com.orion.assistant.core

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Durable fail-closed switch for the local federation boundary.
 * There is intentionally no public unblock API; re-provisioning is a separate flow.
 */
/** Shared monitor: retirement and every federation store are linearized together. */
internal object OrionFederationProcessLock { val LOCK = Any() }

internal class AndroidOrionFederationGate(context: Context) {
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, FILE_NAME))

    fun isBlocked(): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        val base = file.baseFile
        val backup = File(base.absolutePath + ".bak")
        val pending = File(base.absolutePath + ".new")
        require(!entryExists(pending)) {
            "Écriture inachevée du verrou fédéré ORION; refus d'accès jusqu'à récupération."
        }
        if (!entryExists(base) && !entryExists(backup)) return@synchronized false
        require((!entryExists(base) || Files.isRegularFile(base.toPath(), LinkOption.NOFOLLOW_LINKS)) &&
            (!entryExists(backup) || Files.isRegularFile(backup.toPath(), LinkOption.NOFOLLOW_LINKS))) {
            "État du verrou fédéré ORION non sûr; blocage conservateur requis."
        }
        DataInputStream(file.openRead()).use { input ->
            val magic = ByteArray(MAGIC.size).also(input::readFully)
            require(magic.contentEquals(MAGIC)) { "Verrou fédéré ORION corrompu; refus d'accès." }
            require(input.readInt() == VERSION && input.readBoolean() && input.available() == 0) {
                "État du verrou fédéré ORION invalide; refus d'accès."
            }
            true
        }
    }

    fun requireOpen() {
        check(!isBlocked()) {
            "La fédération ORION est verrouillée pour retrait ou récupération. Aucune identité ne sera recréée automatiquement."
        }
    }

    /** Durable, idempotent and deliberately irreversible from this API. */
    fun block(): Boolean = synchronized(OrionFederationProcessLock.LOCK) {
        // Corrupt or interrupted state must not prevent the retirement path from
        // replacing it with a valid durable block. requireOpen() still fails closed.
        if (runCatching { isBlocked() }.getOrDefault(false)) return@synchronized true
        val pending = File(file.baseFile.absolutePath + ".new")
        if (entryExists(pending)) {
            // A stale regular temporary file can be discarded before committing
            // the durable block. Never follow or silently remove a link/special file.
            if (!Files.isRegularFile(pending.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                return@synchronized false
            }
            if (!pending.delete() && entryExists(pending)) return@synchronized false
        }
        val stream = file.startWrite()
        try {
            val output = DataOutputStream(stream)
            output.write(MAGIC)
            output.writeInt(VERSION)
            output.writeBoolean(true)
            output.flush()
            stream.fd.sync()
            file.finishWrite(stream)
            isBlocked()
        } catch (_: Exception) {
            file.failWrite(stream)
            false
        }
    }

    private fun entryExists(file: File): Boolean =
        Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    companion object {
        private const val FILE_NAME = "orion-federation-blocked.v1"
        private const val VERSION = 1
        private val MAGIC = "ORION-FEDERATION-GATE".toByteArray(StandardCharsets.US_ASCII)
    }
}
