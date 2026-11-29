package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PortableDataImportSnapshotTest {
    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Test
    fun callerMutationAfterPreflightCannotChangeManifestOrEntrySet() {
        val root = Files.createTempDirectory("orion-import-snapshot-")
        val payload = "stable snapshot".toByteArray()
        val manifestEntries = mutableListOf(
            PortableDataBundleEntry("memory/snapshot.txt", payload.size.toLong(), sha256(payload))
        )
        val manifest = PortableDataBundleManifest(
            "b".repeat(32),
            1_800_000_000_000L,
            manifestEntries
        )
        val importEntries = mutableListOf<PortableDataImportEntry>()
        val primary = PortableDataImportEntry(
            PortableDataArchiveEntryMetadata(
                "memory/snapshot.txt", payload.size.toLong(), payload.size.toLong(), 0
            )
        ) {
            // Simulate a caller mutating both backing collections from a callback
            // after coordinator preflight but before staging has completed.
            manifestEntries.clear()
            manifestEntries += PortableDataBundleEntry(
                "memory/attacker.txt", 1L, sha256(byteArrayOf(9))
            )
            importEntries += PortableDataImportEntry(
                PortableDataArchiveEntryMetadata("memory/late.txt", 1L, 1L, 0)
            ) { ByteArrayInputStream(byteArrayOf(9)) }
            ByteArrayInputStream(payload)
        }
        importEntries += primary

        val result = PortableDataImportCoordinator.import(
            manifest = manifest,
            entries = importEntries,
            store = PortableDataFileSystemStore(root),
            allowUnsignedLegacy = true
        )

        assertIs<PortableDataImportResult.Imported>(result)
        assertEquals(
            payload.toList(),
            Files.readAllBytes(root.resolve("data/memory/snapshot.txt")).toList()
        )
        assertEquals(false, Files.exists(root.resolve("data/memory/late.txt")))
        assertEquals(false, Files.exists(root.resolve("data/memory/attacker.txt")))
    }
}
