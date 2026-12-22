package com.orion.assistant.core

import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class PortableDataImportCancellationTest {
    @Test
    fun cancellationDuringStagingPropagatesAndDiscardsTheSession() {
        val root = Files.createTempDirectory("orion-cancel-test-")
        val bytes = byteArrayOf(1)
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
        val manifest = PortableDataBundleManifest(
            "a".repeat(32),
            1_800_000_000_000L,
            listOf(PortableDataBundleEntry("memory/cancel.txt", 1L, hash))
        )
        val entry = PortableDataImportEntry(
            PortableDataArchiveEntryMetadata("memory/cancel.txt", 1L, 1L, 0)
        ) {
            object : InputStream() {
                override fun read(): Int {
                    throw CancellationException("Import cancelled by caller")
                }
            }
        }

        assertFailsWith<CancellationException> {
            PortableDataImportCoordinator.import(
                manifest = manifest,
                entries = listOf(entry),
                store = PortableDataFileSystemStore(root),
                allowUnsignedLegacy = true
            )
        }

        assertFalse(Files.exists(root.resolve("data/memory/cancel.txt")))
        val remaining = Files.list(root.resolve(".orion-staging")).use { stream ->
            stream.filter { it.fileName.toString() != ".root.lock" }.count()
        }
        assertFalse(remaining > 0L)
    }
}
