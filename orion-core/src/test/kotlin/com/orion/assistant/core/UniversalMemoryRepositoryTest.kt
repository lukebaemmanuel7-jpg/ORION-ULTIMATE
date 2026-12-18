package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UniversalMemoryRepositoryTest {
    private fun coordinator(enabled: Boolean = true): Pair<UniversalMemoryCoordinator, InMemoryUniversalMemoryRepository> {
        val repo = InMemoryUniversalMemoryRepository()
        return UniversalMemoryCoordinator(repo) { enabled } to repo
    }

    @Test fun domainDeletionDoesNotAffectOtherPartitions() {
        val (memory, repository) = coordinator()
        memory.remember(MemoryWriteRequest(MemoryDomain.PERSONAL, "profile", "Private", "Secret", explicitlyRequested = true, nowEpochMillis = 1))
        memory.remember(MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "web", "Public", "Fact", nowEpochMillis = 2))
        assertEquals(1, memory.deleteDomain(MemoryDomain.PERSONAL))
        assertEquals(0L, repository.count(MemoryDomain.PERSONAL))
        assertEquals(1L, repository.count(MemoryDomain.KNOWLEDGE))
    }

    @Test fun personalMemoryRequiresExplicitRequestAndEnabledSetting() {
        val (disabled, _) = coordinator(false)
        val request = MemoryWriteRequest(
            MemoryDomain.PERSONAL, "profile", "Preference", "French language",
            explicitlyRequested = true, nowEpochMillis = 10
        )
        assertIs<MemoryWriteResult.Rejected>(disabled.remember(request))
        val (enabled, _) = coordinator(true)
        assertIs<MemoryWriteResult.Rejected>(enabled.remember(request.copy(explicitlyRequested = false)))
        assertIs<MemoryWriteResult.Stored>(enabled.remember(request))
    }

    @Test fun tabsAndNewlinesNormalizeLikeOrdinaryWhitespace() {
        val (memory, _) = coordinator()
        val spaced = assertIs<MemoryWriteResult.Stored>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "science", "Solar system", "Two words", nowEpochMillis = 1)
        ))
        val tabbed = assertIs<MemoryWriteResult.Stored>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "science", "Solar${'\t'}system", "Two${'\n'}words", nowEpochMillis = 2)
        ))
        assertEquals(spaced.record.id, tabbed.record.id)
        assertEquals(spaced.record.fingerprint, tabbed.record.fingerprint)
    }

    @Test fun duplicateFingerprintIsIdempotentAndKeepsCreationTime() {
        val (memory, repo) = coordinator()
        val first = assertIs<MemoryWriteResult.Stored>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "science", "Photosynthesis", "Plants convert light", nowEpochMillis = 10)
        ))
        val second = assertIs<MemoryWriteResult.Stored>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "SCIENCE", "photosynthesis", "Plants convert light", nowEpochMillis = 20)
        ))
        assertTrue(first.created)
        assertFalse(second.created)
        assertEquals(first.record.id, second.record.id)
        assertEquals(10L, second.record.createdAtEpochMillis)
        assertEquals(1L, repo.count())
    }

    @Test fun searchRanksSubjectAndTagsAboveBodyAndIsDeterministic() {
        val (memory, _) = coordinator()
        memory.remember(MemoryWriteRequest(
            MemoryDomain.KNOWLEDGE, "tech", "Android security", "General notes",
            tags = setOf("keystore"), importance = 40, nowEpochMillis = 10
        ))
        memory.remember(MemoryWriteRequest(
            MemoryDomain.KNOWLEDGE, "tech", "Miscellaneous", "Android security and keystore",
            importance = 90, nowEpochMillis = 20
        ))
        val results = memory.search(MemorySearchRequest("Android keystore", limit = 2))
        assertEquals("Android security", results.first().subject)
    }

    @Test fun personalMemoryDisabledNeverReturnsPersonalRecordsEvenWhenRequested() {
        val repository = InMemoryUniversalMemoryRepository()
        val enabledWriter = UniversalMemoryCoordinator(repository) { true }
        enabledWriter.remember(MemoryWriteRequest(
            MemoryDomain.PERSONAL, "profile", "Private project", "Secret project",
            explicitlyRequested = true, nowEpochMillis = 1
        ))
        enabledWriter.remember(MemoryWriteRequest(
            MemoryDomain.KNOWLEDGE, "general", "Public project", "Open project",
            nowEpochMillis = 1
        ))
        val memory = UniversalMemoryCoordinator(repository) { false }

        val results = memory.search(
            MemorySearchRequest("project", domains = MemoryDomain.entries.toSet(), limit = 10)
        )

        assertEquals(listOf("Public project"), results.map { it.subject })
    }

    @Test fun domainsRemainIsolated() {
        val (memory, _) = coordinator()
        memory.remember(MemoryWriteRequest(MemoryDomain.PERSONAL, "profile", "A", "Private fact", explicitlyRequested = true, nowEpochMillis = 1))
        memory.remember(MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "general", "A", "Public fact", nowEpochMillis = 1))
        assertEquals(1, memory.search(MemorySearchRequest("fact", setOf(MemoryDomain.KNOWLEDGE))).size)
        assertEquals(2L, memory.count())
        assertEquals(1L, memory.count(MemoryDomain.PERSONAL))
    }

    @Test fun searchSupportsUnicodeScriptsAndAccentNormalization() {
        val (memory, _) = coordinator()
        memory.remember(MemoryWriteRequest(
            MemoryDomain.KNOWLEDGE, "engineering", "Télécommunications",
            "Инженерия мобильных сетей", nowEpochMillis = 1
        ))
        val results = memory.search(MemorySearchRequest("телекоммуникации", setOf(MemoryDomain.KNOWLEDGE)))
        assertEquals(listOf("Télécommunications"), results.map { it.subject })
        assertEquals(1, memory.search(
            MemorySearchRequest("telecommunications", setOf(MemoryDomain.KNOWLEDGE))
        ).size)
    }

    @Test fun rejectsInvalidMetadataAndOversizedContent() {
        val (memory, _) = coordinator()
        assertIs<MemoryWriteResult.Rejected>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, " ", "subject", "content", nowEpochMillis = 1)
        ))
        assertIs<MemoryWriteResult.Rejected>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "general", "subject", "x".repeat(10_001), nowEpochMillis = 1)
        ))
    }
    @Test fun sameContentInDifferentDomainsGetsDistinctStableIds() {
        val (memory, repo) = coordinator()
        val personal = assertIs<MemoryWriteResult.Stored>(memory.remember(
            MemoryWriteRequest(MemoryDomain.PERSONAL, "profile", "A", "Same content",
                explicitlyRequested = true, nowEpochMillis = 1)
        ))
        val knowledge = assertIs<MemoryWriteResult.Stored>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "profile", "A", "Same content", nowEpochMillis = 1)
        ))
        assertTrue(personal.record.id != knowledge.record.id)
        assertEquals(2L, repo.count())
    }

    @Test fun rejectsClockRegressionAndBlankNormalizedTags() {
        val (memory, _) = coordinator()
        memory.remember(MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "general", "A", "Content", nowEpochMillis = 10))
        assertIs<MemoryWriteResult.Rejected>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "general", "A", "Content", nowEpochMillis = 9)
        ))
        assertIs<MemoryWriteResult.Rejected>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "general", "B", "Content", tags = setOf("   "), nowEpochMillis = 10)
        ))
    }

    @Test fun exactDeleteRemovesOnlyRequestedRecord() {
        val (memory, repository) = coordinator()
        val saved = assertIs<MemoryWriteResult.Stored>(memory.remember(
            MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "general", "A", "Content", nowEpochMillis = 1)
        ))
        assertTrue(repository.delete(saved.record.id))
        assertEquals(0L, repository.count())
        assertFalse(repository.delete(saved.record.id))
    }

}
