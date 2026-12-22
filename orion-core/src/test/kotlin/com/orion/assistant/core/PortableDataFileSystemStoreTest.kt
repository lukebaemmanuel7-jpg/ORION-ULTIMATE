package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    @Test fun stagingMakesProgressWhenInputStreamReturnsZero() {
        val root = root()
        val expected = "stream-progress".toByteArray()
        val store = PortableDataFileSystemStore(root)
        val session = store.begin("b".repeat(32))
        val input = object : ByteArrayInputStream(expected) {
            private var returnZeroOnce = true
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (returnZeroOnce) {
                    returnZeroOnce = false
                    return 0
                }
                return super.read(buffer, offset, length)
            }
        }

        try {
            session.stage("data/memory/progress.txt", input, 128)
            assertEquals(1, session.commit(PortableDataConflictPolicy.REJECT_EXISTING))
            assertEquals(expected.toList(), read(root, "data/memory/progress.txt").toList())
        } finally {
            session.rollback()
        }
    }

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
        assertEquals(byteArrayOf(9).toList(), read(root, "data/memory/profile.txt").toList())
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
        val stagingItems = Files.list(root.resolve(".orion-staging")).use { stream ->
            stream.filter { it.fileName.toString() != ".root.lock" }.count()
        }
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
        assertEquals(byteArrayOf(7).toList(), read(root, "data/memory/profile.txt").toList())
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


    @Test fun rootLeaseCoversTheEntireImportSessionAcrossStoreInstances() {
        val root = root()
        val firstStore = PortableDataFileSystemStore(root)
        val secondStore = PortableDataFileSystemStore(root)
        val firstSession = firstStore.begin("b".repeat(32))
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        val waiting = java.util.concurrent.CountDownLatch(1)
        val acquired = java.util.concurrent.CountDownLatch(1)
        try {
            val future = executor.submit {
                waiting.countDown()
                val secondSession = secondStore.begin("c".repeat(32))
                acquired.countDown()
                secondSession.rollback()
            }
            assertTrue(waiting.await(2, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(!acquired.await(150, java.util.concurrent.TimeUnit.MILLISECONDS))
            firstSession.rollback()
            assertTrue(acquired.await(2, java.util.concurrent.TimeUnit.SECONDS))
            future.get(2, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            firstSession.rollback()
            executor.shutdownNow()
        }
    }


    @Test fun startupRecoveryRemovesInterruptedNewFilePublication() {
        val root = root()
        val staging = root.resolve(".orion-staging")
        val session = staging.resolve("${"d".repeat(32)}-crash")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/new.txt"), byteArrayOf(3, 4))
        val journal = PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/new.txt", false, newSize = 2L, newSha256 = hash(byteArrayOf(3, 4)))
        ))!!
        Files.write(session.resolve("transaction.journal"), journal)

        PortableDataFileSystemStore(root)

        assertTrue(!Files.exists(root.resolve("data/memory/new.txt")))
        assertTrue(!Files.exists(session))
    }

    @Test fun startupRecoveryRestoresPreviousFileFromBackup() {
        val root = root()
        val staging = root.resolve(".orion-staging")
        val session = staging.resolve("${"e".repeat(32)}-crash")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/profile.txt"), byteArrayOf(8, 8))
        Files.write(session.resolve("backup/memory/profile.txt"), byteArrayOf(1, 2))
        val journal = PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/profile.txt", true, 2L, hash(byteArrayOf(1, 2)), 2L, hash(byteArrayOf(8, 8)))
        ))!!
        Files.write(session.resolve("transaction.journal"), journal)

        PortableDataFileSystemStore(root)

        assertEquals(byteArrayOf(1, 2).toList(), read(root, "data/memory/profile.txt").toList())
        assertTrue(!Files.exists(session))
    }

    @Test fun startupRecoveryKeepsCommittedFilesAndCleansSession() {
        val root = root()
        val staging = root.resolve(".orion-staging")
        val session = staging.resolve("${"f".repeat(32)}-committed")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/profile.txt"), byteArrayOf(5, 6))
        val journal = PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/profile.txt", false, newSize = 2L, newSha256 = hash(byteArrayOf(5, 6)))
        ))!!
        Files.write(session.resolve("transaction.journal"), journal)
        Files.createFile(session.resolve("COMMITTED"))

        PortableDataFileSystemStore(root)

        assertEquals(byteArrayOf(5, 6).toList(), read(root, "data/memory/profile.txt").toList())
        assertTrue(!Files.exists(session))
    }

    @Test fun startupRecoveryDiscardsSessionThatNeverReachedPreparePhase() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"1".repeat(32)}-orphan")
        Files.createDirectories(session.resolve("payload"))
        Files.createDirectories(session.resolve("backup"))

        PortableDataFileSystemStore(root)

        assertTrue(!Files.exists(session))
    }


    @Test fun committedMarkerSurvivesInterruptedCleanupAfterJournalRemoval() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"2".repeat(32)}-cleanup")
        Files.createDirectories(session.resolve("payload"))
        Files.createDirectories(session.resolve("backup"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/committed.txt"), byteArrayOf(6, 7))
        // Simulates cleanup that already removed the journal but not COMMITTED.
        Files.createFile(session.resolve("COMMITTED"))

        PortableDataFileSystemStore(root)

        assertEquals(byteArrayOf(6, 7).toList(), read(root, "data/memory/committed.txt").toList())
        assertTrue(!Files.exists(session))
    }

    @Test fun startupRetriesRollbackMarkedAsPreviouslyFailed() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"3".repeat(32)}-retry")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/retry.txt"), byteArrayOf(9))
        Files.write(session.resolve("backup/memory/retry.txt"), byteArrayOf(1))
        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/retry.txt", true, 1L, hash(byteArrayOf(1)), 1L, hash(byteArrayOf(9)))
        ))!!)
        Files.writeString(session.resolve("rollback.failed"), "retry on startup")

        PortableDataFileSystemStore(root)

        assertEquals(byteArrayOf(1).toList(), read(root, "data/memory/retry.txt").toList())
        assertTrue(!Files.exists(session))
    }


    @Test fun startupRecoveryFailsClosedWhenBackupFingerprintDoesNotMatch() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"4".repeat(32)}-tampered")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(root.resolve("data/memory/profile.txt"), byteArrayOf(8))
        Files.write(session.resolve("backup/memory/profile.txt"), byteArrayOf(7))
        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/profile.txt", true, 1L, hash(byteArrayOf(1)), 1L, hash(byteArrayOf(8)))
        ))!!)

        assertFailsWith<IllegalArgumentException> {
            PortableDataFileSystemStore(root)
        }
        assertTrue(Files.exists(session))
        assertEquals(byteArrayOf(8).toList(), read(root, "data/memory/profile.txt").toList())
    }


    @Test fun startupRecoveryLeavesVerifiedOriginalWhenBackupWasNeverCreated() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"5".repeat(32)}-before-backup")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        val original = byteArrayOf(2, 4, 6)
        Files.write(root.resolve("data/memory/profile.txt"), original)
        Files.write(session.resolve("payload/memory/profile.txt"), byteArrayOf(9))
        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/profile.txt", true, original.size.toLong(), hash(original), 1L, hash(byteArrayOf(9)))
        ))!!)

        PortableDataFileSystemStore(root)

        assertEquals(original.toList(), read(root, "data/memory/profile.txt").toList())
        assertTrue(!Files.exists(session))
    }

    @Test fun startupRecoveryFailsClosedOnMalformedJournal() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"6".repeat(32)}-malformed")
        Files.createDirectories(session.resolve("payload"))
        Files.createDirectories(session.resolve("backup"))
        Files.writeString(session.resolve("transaction.journal"), "corrupt")

        assertFailsWith<IllegalStateException> {
            PortableDataFileSystemStore(root)
        }
        assertTrue(Files.exists(session))
    }


    @Test fun startupRecoveryPreservesUnexpectedFileAtNewDestination() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"7".repeat(32)}-unexpected")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        val unexpected = byteArrayOf(99, 98)
        Files.write(root.resolve("data/memory/unexpected.txt"), unexpected)
        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/unexpected.txt", false, newSize = 2L, newSha256 = hash(byteArrayOf(1, 2)))
        ))!!)

        assertFailsWith<IllegalArgumentException> { PortableDataFileSystemStore(root) }

        assertEquals(unexpected.toList(), read(root, "data/memory/unexpected.txt").toList())
        assertTrue(Files.exists(session))
    }

    @Test fun startupRecoveryPreservesUnexpectedReplacementDestination() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"8".repeat(32)}-unexpected-replace")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        val original = byteArrayOf(1, 1)
        val unexpected = byteArrayOf(77, 78)
        Files.write(root.resolve("data/memory/profile.txt"), unexpected)
        Files.write(session.resolve("backup/memory/profile.txt"), original)
        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry(
                "data/memory/profile.txt", true, original.size.toLong(), hash(original),
                2L, hash(byteArrayOf(2, 2))
            )
        ))!!)

        assertFailsWith<IllegalArgumentException> { PortableDataFileSystemStore(root) }

        assertEquals(unexpected.toList(), read(root, "data/memory/profile.txt").toList())
        assertEquals(original.toList(), read(root, ".orion-staging/${"8".repeat(32)}-unexpected-replace/backup/memory/profile.txt").toList())
    }



    @Test fun startupRecoveryRestoresBackupWhenCrashHappenedBeforeNewPayloadRename() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"9".repeat(32)}-after-backup")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        val original = byteArrayOf(10, 11, 12)
        // Crash after old destination -> backup, before staged payload -> destination.
        Files.write(session.resolve("backup/memory/profile.txt"), original)
        Files.write(session.resolve("payload/memory/profile.txt"), byteArrayOf(20, 21))
        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry(
                "data/memory/profile.txt", true,
                original.size.toLong(), hash(original),
                2L, hash(byteArrayOf(20, 21))
            )
        ))!!)

        PortableDataFileSystemStore(root)

        assertEquals(original.toList(), read(root, "data/memory/profile.txt").toList())
        assertTrue(!Files.exists(session))
    }

    @Test fun startupRecoveryIsIdempotentAfterEarlierEntriesWereAlreadyRestored() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"a".repeat(32)}-partial-rollback")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        val firstOriginal = byteArrayOf(1, 3, 5)
        val secondOriginal = byteArrayOf(2, 4, 6)
        val firstNew = byteArrayOf(7, 7)
        val secondNew = byteArrayOf(8, 8)
        // First entry is already restored; the second still has a live new file and backup.
        Files.write(root.resolve("data/memory/a.txt"), firstOriginal)
        Files.write(session.resolve("backup/memory/b.txt"), secondOriginal)
        Files.write(root.resolve("data/memory/b.txt"), secondNew)
        Files.write(session.resolve("payload/memory/b.txt"), secondNew)
        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry(
                "data/memory/a.txt", true,
                firstOriginal.size.toLong(), hash(firstOriginal),
                firstNew.size.toLong(), hash(firstNew)
            ),
            PortableDataTransactionEntry(
                "data/memory/b.txt", true,
                secondOriginal.size.toLong(), hash(secondOriginal),
                secondNew.size.toLong(), hash(secondNew)
            )
        ))!!)

        PortableDataFileSystemStore(root)

        assertEquals(firstOriginal.toList(), read(root, "data/memory/a.txt").toList())
        assertEquals(secondOriginal.toList(), read(root, "data/memory/b.txt").toList())
        assertTrue(!Files.exists(session))
    }


    @Test fun rollbackDeletesStagingSymlinkWithoutFollowingItsTarget() {
        val root = root()
        val outside = Files.createTempDirectory("orion-outside-staging-")
        val sentinel = outside.resolve("keep.txt")
        Files.write(sentinel, byteArrayOf(42))
        val store = PortableDataFileSystemStore(root)
        val session = store.begin("b".repeat(32))
        val sessionDirectory = Files.list(root.resolve(".orion-staging")).use { items ->
            items.filter { it.fileName.toString().startsWith("b".repeat(32) + "-") }
                .findFirst().orElseThrow()
        }
        val link = sessionDirectory.resolve("payload/external")
        try {
            Files.createSymbolicLink(link, outside)
        } catch (_: Exception) {
            session.rollback()
            return // Symlink creation is unavailable on this platform.
        }

        session.rollback()

        assertTrue(Files.exists(sentinel))
        assertEquals(byteArrayOf(42).toList(), Files.readAllBytes(sentinel).toList())
        assertTrue(!Files.exists(link, java.nio.file.LinkOption.NOFOLLOW_LINKS))
    }


    @Test fun startupRecoveryRollsBackMixedBatchAfterPartialPublication() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"c".repeat(32)}-mixed-partial")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))

        val newPayload = byteArrayOf(31, 32, 33)
        val original = byteArrayOf(41, 42)
        val replacement = byteArrayOf(51, 52, 53, 54)

        // First journal entry was a new file and has already been published.
        Files.write(root.resolve("data/memory/new-item.bin"), newPayload)
        // Second entry was a replacement: old bytes are backed up and new bytes are live.
        Files.write(session.resolve("backup/memory/profile.bin"), original)
        Files.write(root.resolve("data/memory/profile.bin"), replacement)

        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry(
                "data/memory/new-item.bin", false,
                newSize = newPayload.size.toLong(), newSha256 = hash(newPayload)
            ),
            PortableDataTransactionEntry(
                "data/memory/profile.bin", true,
                original.size.toLong(), hash(original),
                replacement.size.toLong(), hash(replacement)
            )
        ))!!)

        PortableDataFileSystemStore(root)

        assertTrue(!Files.exists(root.resolve("data/memory/new-item.bin")))
        assertEquals(original.toList(), read(root, "data/memory/profile.bin").toList())
        assertTrue(!Files.exists(session))
    }

    @Test fun startupRecoveryRejectsMalformedCommittedMarkerWithoutCleaningSession() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"d".repeat(32)}-bad-commit")
        Files.createDirectories(session.resolve("payload"))
        Files.createDirectories(session.resolve("backup"))
        Files.writeString(session.resolve("COMMITTED"), "not-a-valid-empty-marker")

        assertFailsWith<IllegalArgumentException> {
            PortableDataFileSystemStore(root)
        }

        assertTrue(Files.exists(session))
        assertTrue(Files.exists(session.resolve("COMMITTED")))
    }



    @Test fun startupRecoveryRestoresBackupWhenDestinationIsAbsent() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"e".repeat(32)}-destination-absent")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        val original = byteArrayOf(61, 62, 63)
        Files.write(session.resolve("backup/memory/profile.bin"), original)
        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry(
                "data/memory/profile.bin", true,
                original.size.toLong(), hash(original),
                2L, hash(byteArrayOf(71, 72))
            )
        ))!!)

        PortableDataFileSystemStore(root)

        assertEquals(original.toList(), read(root, "data/memory/profile.bin").toList())
        assertTrue(!Files.exists(session))
    }

    @Test fun startupRecoveryFailsClosedWhenOriginalAndBackupAreBothMissing() {
        val root = root()
        val session = root.resolve(".orion-staging").resolve("${"f".repeat(32)}-missing-original")
        Files.createDirectories(session.resolve("payload/memory"))
        Files.createDirectories(session.resolve("backup/memory"))
        Files.createDirectories(root.resolve("data/memory"))
        Files.write(session.resolve("payload/memory/profile.bin"), byteArrayOf(81, 82))
        Files.write(session.resolve("transaction.journal"), PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry(
                "data/memory/profile.bin", true,
                2L, hash(byteArrayOf(1, 2)),
                2L, hash(byteArrayOf(81, 82))
            )
        ))!!)

        assertFailsWith<IllegalArgumentException> {
            PortableDataFileSystemStore(root)
        }

        assertTrue(Files.exists(session))
        assertTrue(!Files.exists(root.resolve("data/memory/profile.bin")))
        assertEquals(byteArrayOf(81, 82).toList(), read(root, ".orion-staging/${"f".repeat(32)}-missing-original/payload/memory/profile.bin").toList())
    }



    @Test fun injectedFailureAfterBackupRestoresOriginalImmediately() {
        val root = root()
        Files.createDirectories(root.resolve("data/memory"))
        val original = byteArrayOf(1, 2, 3)
        val replacement = byteArrayOf(7, 8, 9)
        Files.write(root.resolve("data/memory/profile.bin"), original)
        val store = PortableDataFileSystemStore(root, PortableDataFaultInjector { point ->
            if (point == PortableDataFaultPoint.AFTER_ORIGINAL_BACKUP) {
                throw IllegalStateException("injected interruption after backup")
            }
        })
        val session = store.begin("1".repeat(32))
        try {
            session.stage("data/memory/profile.bin", ByteArrayInputStream(replacement), 128)
            assertFailsWith<IllegalStateException> {
                session.commit(PortableDataConflictPolicy.REPLACE_EXISTING)
            }
            session.rollback()
            assertEquals(original.toList(), read(root, "data/memory/profile.bin").toList())
        } finally {
            session.rollback()
        }
    }

    @Test fun injectedFailureAfterNewPayloadPublicationRemovesOnlyPublishedPayload() {
        val root = root()
        val bytes = byteArrayOf(11, 12, 13)
        val store = PortableDataFileSystemStore(root, PortableDataFaultInjector { point ->
            if (point == PortableDataFaultPoint.AFTER_PAYLOAD_PUBLISHED) {
                throw IllegalStateException("injected interruption after publication")
            }
        })
        val session = store.begin("2".repeat(32))
        try {
            session.stage("data/memory/new.bin", ByteArrayInputStream(bytes), 128)
            assertFailsWith<IllegalStateException> {
                session.commit(PortableDataConflictPolicy.REJECT_EXISTING)
            }
            session.rollback()
            assertTrue(!Files.exists(root.resolve("data/memory/new.bin")))
        } finally {
            session.rollback()
        }
    }

    @Test fun injectedFailureAfterCommittedMarkerKeepsPublishedData() {
        val root = root()
        val bytes = byteArrayOf(21, 22, 23)
        val store = PortableDataFileSystemStore(root, PortableDataFaultInjector { point ->
            if (point == PortableDataFaultPoint.AFTER_COMMITTED_MARKER) {
                throw IllegalStateException("injected interruption after commit marker")
            }
        })
        val session = store.begin("3".repeat(32))
        try {
            session.stage("data/memory/committed.bin", ByteArrayInputStream(bytes), 128)
            assertEquals(1, session.commit(PortableDataConflictPolicy.REJECT_EXISTING))
            assertEquals(bytes.toList(), read(root, "data/memory/committed.bin").toList())
        } finally {
            session.rollback()
        }
    }



    @Test fun injectedFailureAfterPreparedJournalLeavesLiveTreeUntouched() {
        val root = root()
        val bytes = byteArrayOf(31, 32)
        val store = PortableDataFileSystemStore(root, PortableDataFaultInjector { point ->
            if (point == PortableDataFaultPoint.AFTER_PREPARED_JOURNAL) {
                throw IllegalStateException("injected interruption after prepare")
            }
        })
        val session = store.begin("4".repeat(32))
        try {
            session.stage("data/memory/not-yet-published.bin", ByteArrayInputStream(bytes), 128)
            assertFailsWith<IllegalStateException> {
                session.commit(PortableDataConflictPolicy.REJECT_EXISTING)
            }
            session.rollback()
            assertTrue(!Files.exists(root.resolve("data/memory/not-yet-published.bin")))
        } finally {
            session.rollback()
        }
    }

    @Test fun injectedFailureBeforeCommittedMarkerRollsBackWholeNewPublication() {
        val root = root()
        val bytes = byteArrayOf(41, 42, 43)
        val store = PortableDataFileSystemStore(root, PortableDataFaultInjector { point ->
            if (point == PortableDataFaultPoint.BEFORE_COMMITTED_MARKER) {
                throw IllegalStateException("injected interruption before commit point")
            }
        })
        val session = store.begin("5".repeat(32))
        try {
            session.stage("data/memory/uncommitted.bin", ByteArrayInputStream(bytes), 128)
            assertFailsWith<IllegalStateException> {
                session.commit(PortableDataConflictPolicy.REJECT_EXISTING)
            }
            session.rollback()
            assertTrue(!Files.exists(root.resolve("data/memory/uncommitted.bin")))
        } finally {
            session.rollback()
        }
    }

    @Test fun injectedFailureAfterReplacementPublicationRestoresOldVersion() {
        val root = root()
        Files.createDirectories(root.resolve("data/memory"))
        val original = byteArrayOf(51, 52)
        val replacement = byteArrayOf(61, 62, 63)
        Files.write(root.resolve("data/memory/replaced.bin"), original)
        val store = PortableDataFileSystemStore(root, PortableDataFaultInjector { point ->
            if (point == PortableDataFaultPoint.AFTER_PAYLOAD_PUBLISHED) {
                throw IllegalStateException("injected interruption after replacement")
            }
        })
        val session = store.begin("6".repeat(32))
        try {
            session.stage("data/memory/replaced.bin", ByteArrayInputStream(replacement), 128)
            assertFailsWith<IllegalStateException> {
                session.commit(PortableDataConflictPolicy.REPLACE_EXISTING)
            }
            session.rollback()
            assertEquals(original.toList(), read(root, "data/memory/replaced.bin").toList())
        } finally {
            session.rollback()
        }
    }

}
