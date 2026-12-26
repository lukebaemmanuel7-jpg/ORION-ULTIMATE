package com.orion.assistant.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionDataBackupManagerTest {
    private val manager = OrionDataBackupManager()
    private val passphrase = "ORION-restore-secret-2026".toCharArray()


    @Test fun portableBackupExcludesPrivateVaultAndMetadata() {
        val source = Files.createTempDirectory("orion-source").toFile()
        val target = Files.createTempDirectory("orion-target").toFile()
        val archive = Files.createTempFile("orion-backup", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            File(source, "memory/profile.tsv").writeText("portable")
            File(source, "vault").mkdirs()
            File(source, "vault/private.tsv").writeText("must not export")
            File(source, "metadata").mkdirs()
            File(source, "metadata/schema.json").writeText("internal")
            manager.exportEncrypted(source, archive, passphrase)
            assertEquals(1, manager.importEncrypted(archive, target, passphrase))
            assertEquals("portable", File(target, "memory/profile.tsv").readText())
            assertFalse(File(target, "vault/private.tsv").exists())
            assertFalse(File(target, "metadata/schema.json").exists())
        } finally {
            source.deleteRecursively(); target.deleteRecursively(); archive.delete()
        }
    }


    @Test fun restoreRejectsSymlinkedDataRoot() {
        val source = Files.createTempDirectory("orion-source").toFile()
        val target = Files.createTempDirectory("orion-real-target").toFile()
        val parent = Files.createTempDirectory("orion-link-parent").toFile()
        val link = File(parent, "data-link")
        val archive = Files.createTempFile("orion-backup", ".orionbackup").toFile()
        try {
            File(source, "memory").mkdirs()
            File(source, "memory/profile.tsv").writeText("private")
            manager.exportEncrypted(source, archive, passphrase)
            Files.createSymbolicLink(link.toPath(), target.toPath())
            assertThrows(IllegalArgumentException::class.java) {
                manager.importEncrypted(archive, link, passphrase)
            }
            assertFalse(File(target, "memory/profile.tsv").exists())
        } finally {
            Files.deleteIfExists(link.toPath())
            source.deleteRecursively(); target.deleteRecursively(); parent.deleteRecursively(); archive.delete()
        }
    }

    @Test fun portableBackupRejectsSecretsInSecurityArea() {
        val source = Files.createTempDirectory("orion-source").toFile()
        val archive = Files.createTempFile("orion-backup", ".orionbackup").toFile()
        try {
            File(source, "security").mkdirs()
            File(source, "security/bridge-auth.json").writeText("credential")
            assertThrows(IllegalArgumentException::class.java) {
                manager.exportEncrypted(source, archive, passphrase)
            }
        } finally {
            source.deleteRecursively(); archive.delete()
        }
    }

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
}
