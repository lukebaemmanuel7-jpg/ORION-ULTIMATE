package com.orion.assistant.core

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UniversalMemoryAdvancedPoliciesTest {
    private fun record(id: String, domain: MemoryDomain = MemoryDomain.KNOWLEDGE, updated: Long = 10,
                       importance: Int = 50, tags: Set<String> = setOf("orion")) = MemoryRecord(
        id = id, domain = domain, category = "general", subject = "Sujet $id",
        content = "Contenu ORION mémoire", source = "test", tags = tags,
        createdAtEpochMillis = 1, updatedAtEpochMillis = updated,
        importance = importance, fingerprint = "a".repeat(64)
    )

    @Test fun graphRejectsMissingEndpointsAndSelfLoops() {
        val a = "a".repeat(32)
        val b = "b".repeat(32)
        val missing = UniversalMemoryGraphPolicy.validate(
            MemoryRelation(a, b, MemoryRelationType.RELATED_TO, createdAtEpochMillis = 1),
            setOf(a), emptyList()
        )
        assertIs<MemoryGraphResult.Rejected>(missing)
        val self = UniversalMemoryGraphPolicy.validate(
            MemoryRelation(a, a, MemoryRelationType.RELATED_TO, createdAtEpochMillis = 1),
            setOf(a), emptyList()
        )
        assertIs<MemoryGraphResult.Rejected>(self)
    }

    @Test fun retentionOnlyPlansOldUnpinnedUnprotectedRecords() {
        val old = record("a".repeat(32), updated = 1, importance = 1)
        val recent = record("b".repeat(32), updated = 95)
        val personal = record("c".repeat(32), MemoryDomain.PERSONAL, updated = 1)
        val pinned = record("d".repeat(32), updated = 1)
        val plan = UniversalMemoryRetentionPlanner.plan(
            listOf(old, recent, personal, pinned),
            MemoryRetentionPolicy(
                nowEpochMillis = 100, minimumAgeMillis = 20, maximumRecords = 3,
                pinnedIds = setOf(pinned.id)
            )
        )
        assertEquals(listOf(old.id), plan.candidateIds)
        assertTrue(plan.requiresExplicitApproval)
        assertTrue(personal.id in plan.keepIds)
        assertTrue(pinned.id in plan.keepIds)
    }

    @Test fun selectiveExportAndImportNeverOverwriteConflicts() {
        val a = record("a".repeat(32), tags = setOf("orion", "export"))
        val b = record("b".repeat(32), tags = setOf("orion"))
        val export = UniversalMemorySelectiveTransferPlanner.planExport(
            listOf(a, b), MemoryTransferFilter(requiredTags = setOf("export"))
        )
        assertEquals(listOf(a), export.selected)
        val changed = a.copy(content = "Contenu différent")
        val decisions = UniversalMemorySelectiveTransferPlanner.planImport(listOf(a, b), listOf(changed))
        assertEquals(MemoryImportDisposition.CONFLICT, decisions.first { it.incoming.id == a.id }.disposition)
        assertEquals(MemoryImportDisposition.ADD, decisions.first { it.incoming.id == b.id }.disposition)
    }

    @Test fun invertedIndexPersistsAndRejectsCorruption() {
        val root = Files.createTempDirectory("orion-memory-index")
        val store = PortableMemorySearchIndexStore(root)
        val a = record("a".repeat(32))
        val b = record("b".repeat(32)).copy(subject = "Autre sujet", content = "Autre texte")
        val first = store.rebuild(listOf(a, b))
        assertEquals(1L, first.generation)
        assertEquals(listOf(a.id, b.id).sorted(), store.candidateIds("ORION mémoire"))
        val reopened = PortableMemorySearchIndexStore(root)
        assertEquals(first.sourceDigest, reopened.load()?.sourceDigest)
        val file = root.resolve("data/index/memory-search-index.v1")
        val bytes = Files.readAllBytes(file)
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        Files.write(file, bytes)
        assertEquals(null, reopened.load())
    }
}
