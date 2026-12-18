package com.orion.assistant.core

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableMemorySearchIndexStoreTest {
    private fun record(id: String, subject: String, content: String) = MemoryRecord(
        id = id,
        domain = MemoryDomain.KNOWLEDGE,
        category = "science",
        subject = subject,
        content = content,
        source = "orion://test",
        tags = setOf("approved"),
        createdAtEpochMillis = 1_000L,
        updatedAtEpochMillis = 1_000L,
        importance = 60,
        fingerprint = "b".repeat(64)
    )

    @Test
    fun candidateLookupRequiresTheExactLiveSourceDigest() {
        val root = Files.createTempDirectory("orion-memory-index")
        try {
            val store = PortableMemorySearchIndexStore(root)
            val item = record("a".repeat(32), "Électronique", "Телекоммуникации")
            val snapshot = store.rebuild(listOf(item))

            assertEquals(
                listOf(item.id),
                store.candidateIds("electronique телекоммуникации", snapshot.sourceDigest)
            )
            assertNull(store.candidateIds("electronique", "0".repeat(64)))
            assertNull(store.candidateIds("electronique", "invalid"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun missingIndexReturnsNullRatherThanAFalseEmptySearch() {
        val root = Files.createTempDirectory("orion-memory-index-missing")
        try {
            val store = PortableMemorySearchIndexStore(root)
            assertNull(store.candidateIds("science", "a".repeat(64)))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun indexDirectoriesAndFilesAreOwnerOnly() {
        val root = Files.createTempDirectory("orion-memory-index-permissions")
        try {
            val store = PortableMemorySearchIndexStore(root)
            store.rebuild(listOf(record("c".repeat(32), "Physics", "Optics")))
            val indexDirectory = root.resolve("data").resolve("index")
            val indexFile = indexDirectory.resolve("memory-search-index.v1")
            val directoryPermissions = Files.getPosixFilePermissions(indexDirectory)
            val filePermissions = Files.getPosixFilePermissions(indexFile)
            assertFalse(directoryPermissions.any {
                it.name.startsWith("GROUP_") || it.name.startsWith("OTHERS_")
            })
            assertFalse(filePermissions.any {
                it.name.startsWith("GROUP_") || it.name.startsWith("OTHERS_")
            })
            assertTrue(Files.isRegularFile(indexFile))
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
