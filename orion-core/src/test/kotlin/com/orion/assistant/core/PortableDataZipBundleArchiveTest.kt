package com.orion.assistant.core

import java.nio.file.Files
import java.security.KeyPairGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PortableDataZipBundleArchiveTest {
    private fun keyPair() = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    @Test fun signedArchiveExportsAndImportsWithoutExtractingPaths() {
        val root = Files.createTempDirectory("orion-data-source")
        val destination = Files.createTempFile("orion-data", ".zip")
        Files.deleteIfExists(destination)
        val storeRoot = Files.createTempDirectory("orion-data-target")
        try {
            Files.createDirectories(root.resolve("memory"))
            Files.createDirectories(root.resolve("settings"))
            Files.writeString(root.resolve("memory/profile.txt"), "profile-v1")
            Files.writeString(root.resolve("settings/preferences.json"), """{"voice":true}""")
            val pair = keyPair()
            val exported = PortableDataZipBundleArchive.export(
                root, destination, pair.private, pair.public, 1_800_000_000_000L
            )
            assertEquals(2, exported.files)
            assertTrue(Files.size(destination) > 0L)

            val result = PortableDataZipBundleArchive.import(
                destination, PortableDataFileSystemStore(storeRoot), pair.public
            )
            assertIs<PortableDataImportResult.Imported>(result)
            assertEquals(2, result.filesPublished)
            assertEquals(
                "profile-v1",
                Files.readString(storeRoot.resolve("data/memory/profile.txt"))
            )
            assertEquals(
                """{"voice":true}""",
                Files.readString(storeRoot.resolve("data/settings/preferences.json"))
            )
        } finally {
            root.toFile().deleteRecursively()
            destination.toFile().deleteRecursively()
            storeRoot.toFile().deleteRecursively()
        }
    }

    @Test fun exportRejectsDestinationWhoseSymlinkParentResolvesIntoDataRoot() {
        val root = Files.createTempDirectory("orion-data-source")
        val outside = Files.createTempDirectory("orion-data-outside")
        val link = outside.resolve("source-alias")
        try {
            Files.createDirectories(root.resolve("memory"))
            Files.writeString(root.resolve("memory/profile.txt"), "private")
            Files.createSymbolicLink(link, root)
            val pair = keyPair()
            val destination = link.resolve("backup.zip")
            kotlin.test.assertFails {
                PortableDataZipBundleArchive.export(root, destination, pair.private, pair.public)
            }
            assertTrue(!Files.exists(root.resolve("backup.zip")))
        } finally {
            root.toFile().deleteRecursively()
            outside.toFile().deleteRecursively()
        }
    }

    @Test fun selectiveImportPublishesOnlySelectedCategoryPath() {
        val root = Files.createTempDirectory("orion-data-source")
        val archive = Files.createTempFile("orion-data", ".zip")
        val storeRoot = Files.createTempDirectory("orion-data-target")
        try {
            Files.createDirectories(root.resolve("memory"))
            Files.createDirectories(root.resolve("documents"))
            Files.writeString(root.resolve("memory/one.txt"), "one")
            Files.writeString(root.resolve("documents/two.txt"), "two")
            val pair = keyPair()
            PortableDataZipBundleArchive.export(root, archive, pair.private, pair.public)
            val result = PortableDataZipBundleArchive.import(
                archive,
                PortableDataFileSystemStore(storeRoot),
                pair.public,
                PortableDataZipBundleArchive.ImportOptions(
                    selectedPaths = setOf("memory/one.txt")
                )
            )
            assertIs<PortableDataImportResult.Imported>(result)
            assertEquals(1, result.filesPublished)
            assertTrue(Files.exists(storeRoot.resolve("data/memory/one.txt")))
            assertTrue(!Files.exists(storeRoot.resolve("data/documents/two.txt")))
        } finally {
            root.toFile().deleteRecursively()
            archive.toFile().deleteRecursively()
            storeRoot.toFile().deleteRecursively()
        }
    }

    @Test fun unsignedArchiveRequiresExplicitLegacyMigration() {
        val archive = Files.createTempFile("orion-legacy", ".zip")
        val storeRoot = Files.createTempDirectory("orion-legacy-target")
        try {
            val payload = "legacy".toByteArray()
            val hash = java.security.MessageDigest.getInstance("SHA-256")
                .digest(payload).joinToString("") { "%02x".format(it) }
            val manifest = PortableDataBundleManifest(
                "d".repeat(32), 1_800_000_000_000L,
                listOf(PortableDataBundleEntry("memory/legacy.txt", payload.size.toLong(), hash))
            )
            java.util.zip.ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry(PortableDataZipBundleArchive.MANIFEST_ENTRY))
                zip.write(PortableDataBundleManifestCodec.encode(manifest))
                zip.closeEntry()
                zip.putNextEntry(java.util.zip.ZipEntry("memory/legacy.txt"))
                zip.write(payload)
                zip.closeEntry()
            }
            val result = PortableDataZipBundleArchive.import(
                archive, PortableDataFileSystemStore(storeRoot), trustedPublicKey = null
            )
            val rejected = assertIs<PortableDataImportResult.Rejected>(result)
            assertEquals(
                PortableDataImportResult.Reason.SIGNATURE_REQUIRED_OR_UNTRUSTED,
                rejected.reason
            )
        } finally {
            archive.toFile().deleteRecursively()
            storeRoot.toFile().deleteRecursively()
        }
    }
    @Test fun importRejectsExcessiveZipEntryCountBeforeBuildingUnboundedList() {
        val archive = Files.createTempFile("orion-many-entries", ".zip")
        val storeRoot = Files.createTempDirectory("orion-many-entries-target")
        try {
            java.util.zip.ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
                repeat(PortableDataArchivePolicy.MAX_PAYLOAD_ENTRIES + 3) { index ->
                    zip.putNextEntry(java.util.zip.ZipEntry("unused/$index"))
                    zip.closeEntry()
                }
            }
            val result = PortableDataZipBundleArchive.import(
                archive, PortableDataFileSystemStore(storeRoot), trustedPublicKey = null
            )
            assertIs<PortableDataImportResult.Rejected>(result)
        } finally {
            archive.toFile().deleteRecursively()
            storeRoot.toFile().deleteRecursively()
        }
    }

}
