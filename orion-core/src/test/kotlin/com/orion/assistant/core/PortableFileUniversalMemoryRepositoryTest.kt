package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertContentEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFails

class PortableFileUniversalMemoryRepositoryTest {
    private fun remember(repository: UniversalMemoryRepository, domain: MemoryDomain, subject: String, now: Long = 10): MemoryRecord {
        val coordinator = UniversalMemoryCoordinator(repository) { true }
        return (coordinator.remember(MemoryWriteRequest(
            domain = domain,
            category = "general",
            subject = subject,
            content = "Shared content",
            explicitlyRequested = domain == MemoryDomain.PERSONAL,
            nowEpochMillis = now
        )) as MemoryWriteResult.Stored).record
    }

    @Test fun sharedKotlinPythonV1BinaryVectorMatchesExactly() {
        val fixture = javaClass.getResourceAsStream("/portable-memory-v1-basic.hex")!!
            .bufferedReader(Charsets.US_ASCII).use { it.readText().trim() }
        val expected = fixture.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val record = MemoryRecord(
            id = "0123456789abcdef0123456789abcdef",
            domain = MemoryDomain.KNOWLEDGE,
            category = "science", subject = "Solar system", content = "Two words",
            source = "test", tags = setOf("alpha", "énergie"),
            createdAtEpochMillis = 1, updatedAtEpochMillis = 2,
            importance = 70, fingerprint = "a".repeat(64)
        )
        val root = Files.createTempDirectory("orion-shared-memory-vector")
        val repository = PortableFileUniversalMemoryRepository(root)
        // The codec fixture is intentionally shape-only historical test data;
        // durable repositories reject IDs/fingerprints not derived from content.
        assertEquals(false, repository.upsert(record))
        assertContentEquals(expected, PortableMemoryRecordCodec.encode(record))
        assertEquals(0L, repository.count())
    }

    @Test fun publicCodecRoundTripsPortableRecordsAndRejectsTampering() {
        val record = MemoryRecord(
            id = "0123456789abcdef0123456789abcdef",
            domain = MemoryDomain.KNOWLEDGE, category = "science",
            subject = "Solar system", content = "Two words", source = "test",
            tags = setOf("alpha", "énergie"), createdAtEpochMillis = 1,
            updatedAtEpochMillis = 2, importance = 70, fingerprint = "a".repeat(64)
        )
        val encoded = PortableMemoryRecordCodec.encode(record)
        assertEquals(record, PortableMemoryRecordCodec.decode(encoded))
        val tampered = encoded.copyOf().also { it[it.lastIndex - 1] = (it[it.lastIndex - 1].toInt() xor 1).toByte() }
        assertFails { PortableMemoryRecordCodec.decode(tampered) }
    }
    @Test fun domainDeletionQuarantinesOnlySelectedPortablePartition() {
        val root = Files.createTempDirectory("orion-memory-domain-delete")
        val repository = PortableFileUniversalMemoryRepository(root)
        remember(repository, MemoryDomain.PERSONAL, "Private")
        remember(repository, MemoryDomain.KNOWLEDGE, "Public")
        assertEquals(1, repository.deleteDomain(MemoryDomain.PERSONAL))
        assertEquals(0L, repository.count(MemoryDomain.PERSONAL))
        assertEquals(1L, repository.count(MemoryDomain.KNOWLEDGE))
    }

    @Test fun recordsSurviveRepositoryRecreation() {
        val root = Files.createTempDirectory("orion-memory-persist")
        val first = PortableFileUniversalMemoryRepository(root)
        val saved = remember(first, MemoryDomain.KNOWLEDGE, "Portable memory")
        val reopened = PortableFileUniversalMemoryRepository(root)
        assertEquals(saved, reopened.get(saved.id))
        assertEquals(1L, reopened.count(MemoryDomain.KNOWLEDGE))
    }

    @Test fun identicalContentInDifferentDomainsDoesNotOverwrite() {
        val root = Files.createTempDirectory("orion-memory-domains")
        val repository = PortableFileUniversalMemoryRepository(root)
        val personal = remember(repository, MemoryDomain.PERSONAL, "Same subject")
        val knowledge = remember(repository, MemoryDomain.KNOWLEDGE, "Same subject")
        assertNotEquals(personal.id, knowledge.id)
        assertEquals(2L, repository.count())
        assertEquals(personal, repository.get(personal.id))
        assertEquals(knowledge, repository.get(knowledge.id))
    }

    @Test fun duplicateWritesKeepOneRecordAndOriginalCreationTime() {
        val root = Files.createTempDirectory("orion-memory-dedupe")
        val repository = PortableFileUniversalMemoryRepository(root)
        val first = remember(repository, MemoryDomain.KNOWLEDGE, "Same subject", 10)
        val second = remember(repository, MemoryDomain.KNOWLEDGE, "Same subject", 20)
        assertEquals(first.id, second.id)
        assertEquals(10L, second.createdAtEpochMillis)
        assertEquals(1L, repository.count())
    }

    @Test fun rechecksummedSemanticTamperingFailsClosed() {
        val root = Files.createTempDirectory("orion-memory-semantic-tamper")
        val repository = PortableFileUniversalMemoryRepository(root)
        val saved = remember(repository, MemoryDomain.KNOWLEDGE, "Semantic target")
        val file = root.resolve("data/knowledge/knowledge").resolve(saved.id + ".ormem")
        val forged = saved.copy(content = "Altered content")
        Files.write(file, PortableMemoryRecordCodec.encode(forged))
        assertNull(repository.get(saved.id))
        assertFails { repository.count(MemoryDomain.KNOWLEDGE) }
    }

    @Test fun checksumTamperingFailsClosed() {
        val root = Files.createTempDirectory("orion-memory-tamper")
        val repository = PortableFileUniversalMemoryRepository(root)
        val saved = remember(repository, MemoryDomain.KNOWLEDGE, "Tamper target")
        val file = root.resolve("data/knowledge/knowledge").resolve(saved.id + ".ormem")
        val bytes = Files.readAllBytes(file)
        bytes[bytes.lastIndex - 1] = (bytes[bytes.lastIndex - 1].toInt() xor 0x40).toByte()
        Files.write(file, bytes)
        assertNull(repository.get(saved.id))
        assertFails { repository.count(MemoryDomain.KNOWLEDGE) }
    }

    @Test fun upsertRejectsInvalidRecord() {
        val root = Files.createTempDirectory("orion-memory-invalid")
        val repository = PortableFileUniversalMemoryRepository(root)
        val invalid = MemoryRecord(
            id = "../escape", domain = MemoryDomain.KNOWLEDGE, category = "general",
            subject = "x", content = "y", createdAtEpochMillis = 1,
            importance = 50, fingerprint = "0".repeat(64)
        )
        assertEquals(false, repository.upsert(invalid))
        assertEquals(0L, repository.count())
    }

    @Test fun twoRepositoryInstancesObserveCommittedWrites() {
        val root = Files.createTempDirectory("orion-memory-lock")
        val writer = PortableFileUniversalMemoryRepository(root)
        val reader = PortableFileUniversalMemoryRepository(root)
        val saved = remember(writer, MemoryDomain.TASK, "Task entry")
        assertNotNull(reader.get(saved.id))
        assertTrue(reader.search(MemorySearchRequest("Task")).any { it.id == saved.id })
    }
    @Test fun exactDeletionPersistsAcrossInstances() {
        val root = Files.createTempDirectory("orion-memory-delete")
        val writer = PortableFileUniversalMemoryRepository(root)
        val saved = remember(writer, MemoryDomain.TASK, "Remove this task")
        assertTrue(writer.delete(saved.id))
        val reopened = PortableFileUniversalMemoryRepository(root)
        assertNull(reopened.get(saved.id))
        assertEquals(0L, reopened.count(MemoryDomain.TASK))
    }

}
