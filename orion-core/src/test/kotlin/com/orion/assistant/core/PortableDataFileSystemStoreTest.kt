package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableDataFileSystemStoreTest {
    @Test
    fun stagedPayloadRemainsReadableAfterSuccessfulCommit() {
        val root = Files.createTempDirectory("orion-portable-payload")
        try {
            val store = PortableDataFileSystemStore(root)
            val session = store.begin("0123456789abcdef0123456789abcdef")
            val payload = session.stage(
                "data/memory/facts.enc",
                ByteArrayInputStream("portable-memory".toByteArray()),
                1024L
            )

            assertEquals("portable-memory", payload.openStream().bufferedReader().use { it.readText() })
            assertEquals(1, session.commit(PortableDataConflictPolicy.REPLACE_EXISTING))
            assertEquals("portable-memory", payload.openStream().bufferedReader().use { it.readText() })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun recoveryProcessesEveryInterruptedSessionFromStableSnapshot() {
        val root = Files.createTempDirectory("orion-portable-recovery")
        try {
            PortableDataFileSystemStore(root)
            val staging = Files.createDirectories(root.resolve(".orion-staging"))
            val data = Files.createDirectories(root.resolve("data"))

            val replacement = staging.resolve("session-replacement")
            Files.createDirectories(replacement.resolve("payload"))
            Files.createDirectories(replacement.resolve("backup/memory"))
            Files.createDirectories(data.resolve("memory"))
            writeText(data.resolve("memory/fact.enc"), "uncommitted-new")
            writeText(replacement.resolve("backup/memory/fact.enc"), "previous-value")
            writePreparedJournal(replacement, "data/memory/fact.enc")

            val creation = staging.resolve("session-creation")
            Files.createDirectories(creation.resolve("payload"))
            Files.createDirectories(creation.resolve("backup"))
            Files.createDirectories(data.resolve("knowledge"))
            writeText(data.resolve("knowledge/new.txt"), "uncommitted-file")
            writePreparedJournal(creation, "data/knowledge/new.txt")

            PortableDataFileSystemStore(root)

            assertEquals("previous-value", String(Files.readAllBytes(data.resolve("memory/fact.enc")), Charsets.UTF_8))
            assertFalse(Files.exists(data.resolve("knowledge/new.txt")))
            Files.newDirectoryStream(staging).use { entries ->
                assertFalse(entries.iterator().hasNext())
            }
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun modelAreaQuotaAllowsFourGiBEntries() {
        assertEquals(4L * 1024 * 1024 * 1024, PortableDataArea.MODELS.maxEntryBytes)
    }

    private fun writeText(path: java.nio.file.Path, value: String) {\n        Files.write(path, value.toByteArray(Charsets.UTF_8))\n    }\n\n    private fun writePreparedJournal(session: java.nio.file.Path, path: String) {
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(path.toByteArray(Charsets.UTF_8))
        Files.write(session.resolve("transaction.journal"), "PREPARED\n$encoded\n".toByteArray(Charsets.UTF_8))
    }
}
