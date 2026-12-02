package com.orion.assistant.core

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionDataBackupManagerTest {
    private val manager = OrionDataBackupManager()
    private val passphrase = "ORION-restore-secret-2026".toCharArray()

    @Test fun encryptedExportCanBeRestoredToAnotherDataDirectory() {
        val source = Files.createTempDirectory("orion-source").toFile()
        val target = Files.createTempDirectory("orion-target").toFile()
        val backup = Files.createTempFile("orion-backup", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            File(source, "memory/memory.tsv").writeText("memoire française\nligne deux")
            File(source, "conversations").mkdirs()
            File(source, "conversations/history.tsv").writeText("conversation")
            manager.exportEncrypted(source, backup, passphrase)
            val count = manager.importEncrypted(
                backup, target, passphrase, OrionDataBackupManager.ConflictPolicy.REJECT_EXISTING
            )
            assertEquals(2, count)
            assertEquals("memoire française\nligne deux", File(target, "memory/memory.tsv").readText())
            assertEquals("conversation", File(target, "conversations/history.tsv").readText())
        } finally {
            source.deleteRecursively(); target.deleteRecursively(); backup.delete()
        }
    }

    @Test fun exportRefusesToWriteItsBackupInsideTheDataTree() {
        val source = Files.createTempDirectory("orion-nested-backup").toFile()
        try {
            val fact = File(source, "memory/fact.txt")
            fact.parentFile.mkdirs()
            fact.writeText("preserve this source file")
            val destination = File(source, "backups/orion.orionbackup")
            destination.parentFile.mkdirs()

            assertThrows(IllegalArgumentException::class.java) {
                manager.exportEncrypted(source, destination, passphrase)
            }
            assertEquals("preserve this source file", fact.readText())
            assertFalse(destination.exists())
        } finally {
            source.deleteRecursively()
        }
    }

    @Test fun exportRejectsSymbolicLinksInsideData() {
        val source = Files.createTempDirectory("orion-export-symlink").toFile()
        val outside = Files.createTempFile("orion-outside", ".txt").toFile()
        val backup = Files.createTempFile("orion-export-symlink", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            outside.writeText("outside data")
            Files.createSymbolicLink(File(source, "memory/external.txt").toPath(), outside.toPath())
            assertThrows(IllegalArgumentException::class.java) {
                manager.exportEncrypted(source, backup, passphrase)
            }
            assertEquals("outside data", outside.readText())
        } finally {
            source.deleteRecursively()
            outside.delete()
            backup.delete()
        }
    }

    @Test fun wrongPassphraseDoesNotCreateDataFiles() {
        val source = Files.createTempDirectory("orion-source").toFile()
        val target = Files.createTempDirectory("orion-target").toFile()
        val backup = Files.createTempFile("orion-backup", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            File(source, "memory/memory.tsv").writeText("private")
            manager.exportEncrypted(source, backup, passphrase)
            assertThrows(SecurityException::class.java) {
                manager.importEncrypted(
                    backup, target, "wrong-secret-2026".toCharArray(),
                    OrionDataBackupManager.ConflictPolicy.REJECT_EXISTING
                )
            }
            assertFalse(File(target, "memory/memory.tsv").exists())
        } finally {
            source.deleteRecursively(); target.deleteRecursively(); backup.delete()
        }
    }

    @Test fun rejectExistingPolicyPreservesExistingData() {
        val source = Files.createTempDirectory("orion-source").toFile()
        val target = Files.createTempDirectory("orion-target").toFile()
        val backup = Files.createTempFile("orion-backup", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            File(source, "memory/memory.tsv").writeText("new")
            File(target, "memory").mkdirs()
            File(target, "memory/memory.tsv").writeText("original")
            manager.exportEncrypted(source, backup, passphrase)
            assertThrows(IllegalStateException::class.java) {
                manager.importEncrypted(
                    backup, target, passphrase, OrionDataBackupManager.ConflictPolicy.REJECT_EXISTING
                )
            }
            assertEquals("original", File(target, "memory/memory.tsv").readText())
        } finally {
            source.deleteRecursively(); target.deleteRecursively(); backup.delete()
        }
    }

    @Test fun keepExistingPolicyImportsOnlyNonConflictingFiles() {
        val source = Files.createTempDirectory("orion-source").toFile()
        val target = Files.createTempDirectory("orion-target").toFile()
        val backup = Files.createTempFile("orion-backup", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            File(source, "memory/memory.tsv").writeText("new")
            File(source, "knowledge").mkdirs()
            File(source, "knowledge/knowledge.tsv").writeText("knowledge")
            File(target, "memory").mkdirs()
            File(target, "memory/memory.tsv").writeText("preserve")
            manager.exportEncrypted(source, backup, passphrase)
            val count = manager.importEncrypted(
                backup, target, passphrase, OrionDataBackupManager.ConflictPolicy.KEEP_EXISTING
            )
            assertEquals(1, count)
            assertEquals("preserve", File(target, "memory/memory.tsv").readText())
            assertTrue(File(target, "knowledge/knowledge.tsv").isFile)
        } finally {
            source.deleteRecursively(); target.deleteRecursively(); backup.delete()
        }
    }
    @Test fun exportEnforcesTheSamePerCategoryQuotaAsPortableDataStaging() {
        val source = Files.createTempDirectory("orion-category-quota").toFile()
        val backup = Files.createTempFile("orion-category-quota", ".orionbackup").toFile()
        try {
            val memory = File(source, "memory/oversized-memory.bin")
            memory.parentFile.mkdirs()
            FileOutputStream(memory).use { output ->
                output.write(ByteArray(8 * 1024 * 1024 + 1))
            }
            assertThrows(IllegalArgumentException::class.java) {
                manager.exportEncrypted(source, backup, passphrase)
            }
            assertFalse(backup.length() > 0L)
        } finally {
            source.deleteRecursively()
            backup.delete()
        }
    }

    @Test fun streamingBackupRoundTripsModelLargerThanLegacyEnvelopeLimit() {
        val source = Files.createTempDirectory("orion-large-source").toFile()
        val target = Files.createTempDirectory("orion-large-target").toFile()
        val backup = Files.createTempFile("orion-large-backup", ".orionbackup").toFile()
        try {
            val model = File(source, "models/large-model.gguf")
            model.parentFile.mkdirs()
            val random = java.util.Random(73L)
            FileOutputStream(model).use { output ->
                val block = ByteArray(1024 * 1024)
                repeat(70) {
                    random.nextBytes(block)
                    output.write(block)
                }
            }
            manager.exportEncrypted(source, backup, passphrase)
            val restored = manager.importEncrypted(backup, target, passphrase)
            assertEquals(1, restored)
            assertEquals(70L * 1024 * 1024, File(target, "models/large-model.gguf").length())
        } finally {
            source.deleteRecursively()
            target.deleteRecursively()
            backup.delete()
        }
    }

    @Test fun corruptedStreamingBackupDoesNotPublishAnyData() {
        val source = Files.createTempDirectory("orion-corrupt-source").toFile()
        val target = Files.createTempDirectory("orion-corrupt-target").toFile()
        val backup = Files.createTempFile("orion-corrupt-backup", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            File(source, "memory/fact.txt").writeText("authenticated content")
            manager.exportEncrypted(source, backup, passphrase)
            val bytes = backup.readBytes()
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
            backup.writeBytes(bytes)
            assertThrows(SecurityException::class.java) {
                manager.importEncrypted(backup, target, passphrase)
            }
            assertFalse(File(target, "memory/fact.txt").exists())
        } finally {
            source.deleteRecursively()
            target.deleteRecursively()
            backup.delete()
        }
    }

    @Test fun restorePreflightRejectsInsufficientFreeSpaceBeforeExtractingFiles() {
        val source = Files.createTempDirectory("orion-preflight-source").toFile()
        val target = Files.createTempDirectory("orion-preflight-target").toFile()
        val backup = Files.createTempFile("orion-preflight", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            File(source, "memory/fact.txt").writeText("authenticated restore content")
            manager.exportEncrypted(source, backup, passphrase)

            val constrainedManager = OrionDataBackupManager(usableSpaceProvider = { 1L })
            assertThrows(IllegalArgumentException::class.java) {
                constrainedManager.importEncrypted(backup, target, passphrase)
            }
            assertFalse(File(target, "memory/fact.txt").exists())
        } finally {
            source.deleteRecursively()
            target.deleteRecursively()
            backup.delete()
        }
    }

    @Test fun restoreRejectsUnknownDataCategory() {
        val target = Files.createTempDirectory("orion-target").toFile()
        val backup = Files.createTempFile("orion-invalid-category", ".orionbackup").toFile()
        try {
            val archive = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(archive).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("data/untrusted/payload.bin"))
                zip.write(byteArrayOf(1, 2, 3))
                zip.closeEntry()
            }
            backup.writeBytes(OrionDataBackupCipher().encrypt(archive.toByteArray(), passphrase))
            assertThrows(IllegalArgumentException::class.java) {
                manager.importEncrypted(backup, target, passphrase)
            }
            assertFalse(File(target, "untrusted/payload.bin").exists())
        } finally {
            target.deleteRecursively()
            backup.delete()
        }
    }

    @Test fun restoreRejectsSymbolicLinkInDestinationPath() {
        val source = Files.createTempDirectory("orion-source").toFile()
        val target = Files.createTempDirectory("orion-target").toFile()
        val backup = Files.createTempFile("orion-symlink", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            File(source, "memory/private.tsv").writeText("must not escape")
            File(target, "knowledge").mkdirs()
            Files.createSymbolicLink(
                File(target, "memory").toPath(),
                File(target, "knowledge").toPath()
            )
            manager.exportEncrypted(source, backup, passphrase)
            assertThrows(IllegalArgumentException::class.java) {
                manager.importEncrypted(backup, target, passphrase)
            }
            assertFalse(File(target, "knowledge/private.tsv").exists())
        } finally {
            source.deleteRecursively()
            target.deleteRecursively()
            backup.delete()
        }
    }

}
