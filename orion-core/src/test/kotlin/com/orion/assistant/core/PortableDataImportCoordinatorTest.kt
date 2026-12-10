package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.security.KeyPairGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PortableDataImportCoordinatorTest {
    private fun hash(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun manifest(path: String, bytes: ByteArray) = PortableDataBundleManifest(
        "e".repeat(32), 1_800_000_000_000L,
        listOf(PortableDataBundleEntry(path, bytes.size.toLong(), hash(bytes)))
    )

    private class FakeStore(
        private val existing: MutableMap<String, ByteArray> = mutableMapOf(),
        private val failCommit: Boolean = false
    ) : PortableDataStagingStore {
        var rolledBack = false
        var committed = false
        val live = existing
        override fun begin(bundleId: String) = object : PortableDataStagingSession {
            val staged = linkedMapOf<String, ByteArray>()
            override fun stage(path: String, input: InputStream, maxBytes: Long): PortableDataPayload {
                val out = ByteArrayOutputStream()
                input.use { source ->
                    val buffer = ByteArray(1024)
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        if (out.size().toLong() + n > maxBytes) error("quota")
                        out.write(buffer, 0, n)
                    }
                }
                staged[path] = out.toByteArray()
                val bytes = staged.getValue(path)
                return PortableDataPayload { ByteArrayInputStream(bytes) }
            }
            override fun commit(conflictPolicy: PortableDataConflictPolicy): Int {
                if (failCommit) error("simulated commit failure")
                val conflicts = staged.keys.filter { it in live }
                if (conflicts.isNotEmpty() &&
                    conflictPolicy == PortableDataConflictPolicy.REJECT_EXISTING) error("conflict")
                val publish = when (conflictPolicy) {
                    PortableDataConflictPolicy.REJECT_EXISTING,
                    PortableDataConflictPolicy.REPLACE_EXISTING -> staged
                    PortableDataConflictPolicy.KEEP_EXISTING -> staged.filterKeys { it !in live }
                }
                live.putAll(publish)
                committed = true
                return publish.size
            }
            override fun rollback() {
                staged.clear()
                rolledBack = true
            }
        }
    }

    private fun importEntry(path: String, bytes: ByteArray) = PortableDataImportEntry(
        PortableDataArchiveEntryMetadata(path, bytes.size.toLong(), bytes.size.toLong(), 0)
    ) { ByteArrayInputStream(bytes) }

    @Test fun validBundlePublishesOnlyAfterVerification() {
        val bytes = "validated".toByteArray()
        val store = FakeStore()
        val result = PortableDataImportCoordinator.import(
            manifest("memory/profile.txt", bytes),
            listOf(importEntry("memory/profile.txt", bytes)), store, allowUnsignedLegacy = true
        )
        assertIs<PortableDataImportResult.Imported>(result)
        assertEquals(bytes.toList(), store.live.getValue("data/memory/profile.txt").toList())
        assertTrue(store.committed)
        assertTrue(!store.rolledBack)
    }

    @Test fun hashMismatchNeverPublishesAndRollsBack() {
        val expected = byteArrayOf(1, 2, 3)
        val actual = byteArrayOf(3, 2, 1)
        val store = FakeStore()
        val result = PortableDataImportCoordinator.import(
            manifest("memory/a.bin", expected), listOf(importEntry("memory/a.bin", actual)), store, allowUnsignedLegacy = true
        )
        assertEquals(PortableDataImportResult.Reason.PAYLOAD_VERIFICATION_FAILED,
            assertIs<PortableDataImportResult.Rejected>(result).reason)
        assertTrue(store.live.isEmpty())
        assertTrue(store.rolledBack)
    }

    @Test fun existingDataIsRejectedByDefaultWithoutOverwrite() {
        val bytes = byteArrayOf(8)
        val store = FakeStore(mutableMapOf("data/memory/a.bin" to byteArrayOf(9)))
        val result = PortableDataImportCoordinator.import(
            manifest("memory/a.bin", bytes), listOf(importEntry("memory/a.bin", bytes)), store, allowUnsignedLegacy = true
        )
        assertEquals(PortableDataImportResult.Reason.COMMIT_FAILED,
            assertIs<PortableDataImportResult.Rejected>(result).reason)
        assertEquals(byteArrayOf(9).toList(), store.live.getValue("data/memory/a.bin")!!.toList())
        assertTrue(store.rolledBack)
    }

    @Test fun keepExistingPreservesOldFileAndAddsNewFiles() {
        val bytes = byteArrayOf(8)
        val store = FakeStore(mutableMapOf("data/memory/a.bin" to byteArrayOf(9)))
        val result = PortableDataImportCoordinator.import(
            manifest("memory/a.bin", bytes), listOf(importEntry("memory/a.bin", bytes)),
            store, PortableDataConflictPolicy.KEEP_EXISTING, allowUnsignedLegacy = true
        )
        assertEquals(0, assertIs<PortableDataImportResult.Imported>(result).filesPublished)
        assertEquals(byteArrayOf(9).toList(), store.live.getValue("data/memory/a.bin")!!.toList())
    }

    @Test fun failedCommitTriggersRollbackAndKeepsLiveData() {
        val bytes = byteArrayOf(8)
        val store = FakeStore(mutableMapOf("data/memory/old.bin" to byteArrayOf(7)), failCommit = true)
        val result = PortableDataImportCoordinator.import(
            manifest("memory/new.bin", bytes), listOf(importEntry("memory/new.bin", bytes)), store, allowUnsignedLegacy = true
        )
        assertEquals(PortableDataImportResult.Reason.COMMIT_FAILED,
            assertIs<PortableDataImportResult.Rejected>(result).reason)
        assertEquals(setOf("data/memory/old.bin"), store.live.keys)
        assertTrue(store.rolledBack)
    }

    @Test fun signatureIsRequiredUnlessLegacyModeIsExplicit() {
        val bytes = byteArrayOf(4, 5)
        val store = FakeStore()
        val result = PortableDataImportCoordinator.import(
            manifest("memory/signed.bin", bytes),
            listOf(importEntry("memory/signed.bin", bytes)), store
        )
        assertEquals(PortableDataImportResult.Reason.SIGNATURE_REQUIRED_OR_UNTRUSTED,
            assertIs<PortableDataImportResult.Rejected>(result).reason)
        assertTrue(store.live.isEmpty())
    }

    @Test fun trustedSignatureAllowsImport() {
        val bytes = byteArrayOf(6, 7)
        val bundleManifest = manifest("memory/signed.bin", bytes)
        val manifestBytes = PortableDataBundleManifestCodec.encode(bundleManifest)
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val signature = PortableDataBundleSignature.sign(manifestBytes, pair.private, pair.public)
        val store = FakeStore()
        val result = PortableDataImportCoordinator.import(
            bundleManifest, listOf(importEntry("memory/signed.bin", bytes)), store,
            signatureEnvelope = signature, trustedPublicKey = pair.public
        )
        assertIs<PortableDataImportResult.Imported>(result)
        assertTrue(store.committed)
    }

    @Test fun archivePreflightRejectsBeforeStagingBegins() {
        val bytes = byteArrayOf(1)
        val store = FakeStore()
        val invalid = importEntry("../escape", bytes)
        val result = PortableDataImportCoordinator.import(
            manifest("memory/a.bin", bytes), listOf(invalid), store, allowUnsignedLegacy = true
        )
        assertEquals(PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED,
            assertIs<PortableDataImportResult.Rejected>(result).reason)
        assertTrue(store.live.isEmpty())
        assertTrue(!store.rolledBack)
    }
}
