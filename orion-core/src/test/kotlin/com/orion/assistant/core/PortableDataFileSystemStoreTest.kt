package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PortableDataFileSystemStoreTest {
    private fun hash(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun entry(path: String, bytes: ByteArray) = PortableDataImportEntry(
        PortableDataArchiveEntryMetadata(path, bytes.size.toLong(), bytes.size.toLong(), 0)
    ) { ByteArrayInputStream(bytes) }

    private fun manifest(path: String, bytes: ByteArray) = PortableDataBundleManifest(
        "a".repeat(32), 1_800_000_000_000L,
        listOf(PortableDataBundleEntry(path, bytes.size.toLong(), hash(bytes)))
    )

    private fun root() = Files.createTempDirectory("orion-data-test-")

    private fun read(root: java.nio.file.Path, relative: String) =
        Files.readAllBytes(root.resolve(relative))

    @Test fun verifiedPayloadIsPublishedUnderDataRoot() {
        val root = root()
        val bytes = "portable-memory".toByteArray()
        val result = PortableDataImportCoordinator.import(
            manifest("memory/profile.txt", bytes),
            listOf(entry("memory/profile.txt", bytes)),
            PortableDataFileSystemStore(root),
            allowUnsignedLegacy = true
        )
        assertIs<PortableDataImportResult.Imported>(result)
        assertEquals(bytes.toList(), read(root, "data/memory/profile.txt").toList())
        assertTrue(!Files.exists(root.resolve(".orion-staging").resolve("a".repeat(32))))
    }

    @Test fun defaultConflictPolicyPreservesExistingFile() {
        val root = root()
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/profile.txt"), byteArrayOf(9))
        val bytes = byteArrayOf(1, 2)
        val result = PortableDataImportCoordinator.import(
            manifest("memory/profile.txt", bytes),
            listOf(entry("memory/profile.txt", bytes)),
            PortableDataFileSystemStore(root),
            allowUnsignedLegacy = true
        )
        assertEquals(PortableDataImportResult.Reason.COMMIT_FAILED,
            assertIs<PortableDataImportResult.Rejected>(result).reason)
        assertEquals(listOf(9), read(root, "data/memory/profile.txt").toList())
    }

    @Test fun replacePolicyPublishesNewFileAndPreservesNoStagingResidue() {
        val root = root()
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/profile.txt"), byteArrayOf(9))
        val bytes = byteArrayOf(4, 5, 6)
        val result = PortableDataImportCoordinator.import(
            manifest("memory/profile.txt", bytes),
            listOf(entry("memory/profile.txt", bytes)),
            PortableDataFileSystemStore(root),
            PortableDataConflictPolicy.REPLACE_EXISTING,
            allowUnsignedLegacy = true
        )
        assertIs<PortableDataImportResult.Imported>(result)
        assertEquals(bytes.toList(), read(root, "data/memory/profile.txt").toList())
        val stagingItems = Files.list(root.resolve(".orion-staging")).use { it.count() }
        assertEquals(0L, stagingItems)
    }

    @Test fun keepExistingLeavesOldBytesUntouched() {
        val root = root()
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/profile.txt"), byteArrayOf(7))
        val bytes = byteArrayOf(2)
        val result = PortableDataImportCoordinator.import(
            manifest("memory/profile.txt", bytes),
            listOf(entry("memory/profile.txt", bytes)),
            PortableDataFileSystemStore(root),
            PortableDataConflictPolicy.KEEP_EXISTING,
            allowUnsignedLegacy = true
        )
        assertEquals(0, assertIs<PortableDataImportResult.Imported>(result).filesPublished)
        assertEquals(listOf(7), read(root, "data/memory/profile.txt").toList())
    }

    @Test fun symlinkedDestinationDirectoryIsRejected() {
        val root = root()
        val outside = Files.createTempDirectory("orion-outside-")
        Files.createDirectories(root.resolve("data"))
        runCatching { Files.createSymbolicLink(root.resolve("data/memory"), outside) }
            .onFailure { return } // Platform does not permit symlink creation.
        val bytes = byteArrayOf(1)
        val result = PortableDataImportCoordinator.import(
            manifest("memory/profile.txt", bytes),
            listOf(entry("memory/profile.txt", bytes)),
            PortableDataFileSystemStore(root),
            allowUnsignedLegacy = true
        )
        assertEquals(PortableDataImportResult.Reason.COMMIT_FAILED,
            assertIs<PortableDataImportResult.Rejected>(result).reason)
        assertTrue(!Files.exists(outside.resolve("profile.txt")))
    }

    @Test fun startupRecoveryRollsBackAnInterruptedNewFilePublication() {
        val root = root()
        val session = root.resolve(".orion-staging/recovery-new")
        Files.createDirectories(session.resolve("payload"))
        Files.createDirectories(session.resolve("backup"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/profile.txt"), byteArrayOf(3, 3))
        val encoded = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("data/memory/profile.txt".toByteArray(Charsets.UTF_8))
        Files.writeString(session.resolve("transaction.journal"), "PREPARED\\n$encoded\\n")
        // No staged copy and no backup: the new file had already moved live.
        PortableDataFileSystemStore(root)
        assertTrue(!Files.exists(root.resolve("data/memory/profile.txt")))
        assertEquals(0L, Files.list(root.resolve(".orion-staging")).use { it.count() })
    }

    @Test fun startupRecoveryRestoresPreviousFileFromBackup() {
        val root = root()
        val session = root.resolve(".orion-staging/recovery-replace")
        Files.createDirectories(session.resolve("payload"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/profile.txt"), byteArrayOf(8, 8))
        Files.write(session.resolve("backup/memory/profile.txt"), byteArrayOf(1, 2, 3))
        val encoded = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("data/memory/profile.txt".toByteArray(Charsets.UTF_8))
        Files.writeString(session.resolve("transaction.journal"), "PREPARED\\n$encoded\\n")
        PortableDataFileSystemStore(root)
        assertEquals(listOf(1, 2, 3), read(root, "data/memory/profile.txt").toList())
        assertEquals(0L, Files.list(root.resolve(".orion-staging")).use { it.count() })
    }

    @Test fun startupRecoveryCleansCommittedTransactionWithoutUndoingData() {
        val root = root()
        val session = root.resolve(".orion-staging/recovery-committed")
        Files.createDirectories(session.resolve("payload"))
        Files.createDirectories(session.resolve("backup"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/profile.txt"), byteArrayOf(5, 6))
        Files.writeString(session.resolve("transaction.journal"), "COMMITTED\\n")
        PortableDataFileSystemStore(root)
        assertEquals(listOf(5, 6), read(root, "data/memory/profile.txt").toList())
        assertEquals(0L, Files.list(root.resolve(".orion-staging")).use { it.count() })
    }

}
