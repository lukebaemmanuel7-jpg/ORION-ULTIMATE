package com.orion.assistant.core

import java.nio.file.Files
import java.security.KeyPairGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PortableDataEncryptedZipBundleArchiveTest {

    @Test fun plaintextStagingUsesPrivateTempDirectoryAndCleansItAfterExportAndImport() {
        val root = Files.createTempDirectory("orion-encrypted-source")
        val archive = Files.createTempFile("orion-encrypted", ".orionzip")
        val target = Files.createTempDirectory("orion-encrypted-target")
        val privateTemp = Files.createTempDirectory("orion-private-temp-root")
        val previousTemp = System.getProperty("java.io.tmpdir")
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        try {
            Files.createDirectories(root.resolve("memory"))
            Files.writeString(root.resolve("memory/profile.txt"), "private staging test")
            System.setProperty("java.io.tmpdir", privateTemp.toString())
            PortableDataEncryptedZipBundleArchive.export(
                root, archive, pair.private, pair.public, "portable-passphrase-2026".toCharArray()
            )
            Files.list(privateTemp).use { assertEquals(0L, it.count()) }
            val imported = PortableDataEncryptedZipBundleArchive.import(
                archive, PortableDataFileSystemStore(target), pair.public,
                "portable-passphrase-2026".toCharArray()
            )
            assertIs<PortableDataImportResult.Imported>(imported)
            Files.list(privateTemp).use { assertEquals(0L, it.count()) }
        } finally {
            if (previousTemp != null) System.setProperty("java.io.tmpdir", previousTemp)
            else System.clearProperty("java.io.tmpdir")
            root.toFile().deleteRecursively()
            archive.toFile().deleteRecursively()
            target.toFile().deleteRecursively()
            privateTemp.toFile().deleteRecursively()
        }
    }

    @Test fun encryptedArchiveHidesPayloadAndRoundTripsAfterSignatureVerification() {
        val root = Files.createTempDirectory("orion-encrypted-source")
        val archive = Files.createTempFile("orion-encrypted", ".orionzip")
        val target = Files.createTempDirectory("orion-encrypted-target")
        val fixtureContent = "Sample ORION test data"
        val passphrase = "portable-passphrase-2026".toCharArray()
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        try {
            Files.createDirectories(root.resolve("memory"))
            Files.writeString(root.resolve("memory/profile.txt"), fixtureContent)
            val exported = PortableDataEncryptedZipBundleArchive.export(
                root, archive, pair.private, pair.public, passphrase, 1_800_000_000_000L
            )
            assertEquals(1, exported.files)
            val bytes = Files.readAllBytes(archive)
            assertTrue(!String(bytes, Charsets.ISO_8859_1).contains(fixtureContent))
            val imported = PortableDataEncryptedZipBundleArchive.import(
                archive, PortableDataFileSystemStore(target), pair.public,
                "portable-passphrase-2026".toCharArray()
            )
            assertIs<PortableDataImportResult.Imported>(imported)
            assertEquals(fixtureContent, Files.readString(target.resolve("data/memory/profile.txt")))
        } finally {
            passphrase.fill(0.toChar())
            root.toFile().deleteRecursively()
            archive.toFile().deleteRecursively()
            target.toFile().deleteRecursively()
        }
    }

    @Test fun encryptedExportRejectsSymlinkParentThatResolvesIntoDataRoot() {
        val root = Files.createTempDirectory("orion-encrypted-source")
        val outside = Files.createTempDirectory("orion-encrypted-outside")
        val link = outside.resolve("source-alias")
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        try {
            Files.createDirectories(root.resolve("memory"))
            Files.writeString(root.resolve("memory/profile.txt"), "private")
            Files.createSymbolicLink(link, root)
            kotlin.test.assertFails {
                PortableDataEncryptedZipBundleArchive.export(
                    root, link.resolve("backup.orionzip"), pair.private, pair.public,
                    "portable-passphrase-2026".toCharArray()
                )
            }
            assertTrue(!Files.exists(root.resolve("backup.orionzip")))
        } finally {
            root.toFile().deleteRecursively()
            outside.toFile().deleteRecursively()
        }
    }

    @Test fun wrongPassphraseNeverPublishesPlaintext() {
        val root = Files.createTempDirectory("orion-encrypted-source")
        val archive = Files.createTempFile("orion-encrypted", ".orionzip")
        val target = Files.createTempDirectory("orion-encrypted-target")
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        try {
            Files.createDirectories(root.resolve("memory"))
            Files.writeString(root.resolve("memory/profile.txt"), "confidential")
            PortableDataEncryptedZipBundleArchive.export(
                root, archive, pair.private, pair.public, "correct-horse-battery".toCharArray()
            )
            val result = PortableDataEncryptedZipBundleArchive.import(
                archive, PortableDataFileSystemStore(target), pair.public,
                "incorrect-horse-battery".toCharArray()
            )
            assertIs<PortableDataImportResult.Rejected>(result)
            assertTrue(!Files.exists(target.resolve("data/memory/profile.txt")))
        } finally {
            root.toFile().deleteRecursively()
            archive.toFile().deleteRecursively()
            target.toFile().deleteRecursively()
        }
    }
}
