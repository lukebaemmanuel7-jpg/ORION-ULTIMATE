package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UniversalMemoryRepositoryTest {
    private fun coordinator(enabled: Boolean = true): Pair<UniversalMemoryCoordinator, InMemoryUniversalMemoryRepository> {
        val repo = InMemoryUniversalMemoryRepository()
        return UniversalMemoryCoordinator(
            repo,
            personalMemoryEnabled = { enabled },
            knowledgeAutoSaveEnabled = { true }
        ) to repo
    }

    @Test fun domainDeletionDoesNotAffectOtherPartitions() {
        val (memory, repository) = coordinator()
        memory.remember(MemoryWriteRequest(MemoryDomain.PERSONAL, "profile", "Private", "Secret", explicitlyRequested = true, nowEpochMillis = 1))
        memory.remember(MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "web", "Public", "Fact", nowEpochMillis = 2))
        assertEquals(1, memory.deleteDomain(MemoryDomain.PERSONAL, explicitlyConfirmed = true))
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


    @Test fun conversationAndTaskMemoryRequireOptInForWritesAndReads() {
        val repo = InMemoryUniversalMemoryRepository()
        val disabled = UniversalMemoryCoordinator(
            repo,
            personalMemoryEnabled = { true },
            conversationMemoryEnabled = { false },
            taskMemoryEnabled = { false }
        )
        val conversation = MemoryWriteRequest(
            MemoryDomain.CONVERSATION, "chat", "Question", "Secret exchange context",
            explicitlyRequested = true, nowEpochMillis = 1
        )
        val task = MemoryWriteRequest(
            MemoryDomain.TASK, "mission", "Task", "Operational context",
            explicitlyRequested = true, nowEpochMillis = 1
        )
        assertIs<MemoryWriteResult.Rejected>(disabled.remember(conversation))
        assertIs<MemoryWriteResult.Rejected>(disabled.remember(task))
        assertEquals(0L, disabled.count(MemoryDomain.CONVERSATION))
        assertEquals(0L, disabled.count(MemoryDomain.TASK))

        val enabled = UniversalMemoryCoordinator(
            repo,
            personalMemoryEnabled = { true },
            conversationMemoryEnabled = { true },
            taskMemoryEnabled = { true }
        )
        assertIs<MemoryWriteResult.Stored>(enabled.remember(conversation))
        assertIs<MemoryWriteResult.Stored>(enabled.remember(task))
        assertEquals(2, enabled.search(MemorySearchRequest("context", setOf(MemoryDomain.TASK, MemoryDomain.CONVERSATION))).size)
    }

    @Test fun allowedDomainArgumentsCannotBypassMemoryReadConsent() {
        val repo = InMemoryUniversalMemoryRepository()
        val enabled = UniversalMemoryCoordinator(repo, personalMemoryEnabled = { true })
        val personal = MemoryWriteRequest(
            MemoryDomain.PERSONAL, "profile", "Preference", "Private language",
            explicitlyRequested = true, nowEpochMillis = 1
        )
        assertIs<MemoryWriteResult.Stored>(enabled.remember(personal))
        val disabled = UniversalMemoryCoordinator(repo, personalMemoryEnabled = { false })
        assertTrue(disabled.search(MemorySearchRequest("language", setOf(MemoryDomain.PERSONAL))).isEmpty())
        assertEquals(0L, disabled.count(MemoryDomain.PERSONAL))
        assertEquals(0, disabled.deleteDomain(MemoryDomain.PERSONAL))
        assertEquals(1, disabled.deleteDomain(MemoryDomain.PERSONAL, explicitlyConfirmed = true))
    }

    @Test fun knowledgeMemoryRequiresExplicitApprovalUnlessItsSeparateOptInIsEnabled() {
        val repo = InMemoryUniversalMemoryRepository()
        val default = UniversalMemoryCoordinator(repo, personalMemoryEnabled = { false })
        val request = MemoryWriteRequest(
            MemoryDomain.KNOWLEDGE, "science", "Fact", "Knowledge item", nowEpochMillis = 1
        )
        assertIs<MemoryWriteResult.Rejected>(default.remember(request))
        assertIs<MemoryWriteResult.Stored>(default.remember(request.copy(explicitlyRequested = true)))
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

    @Test fun domainsRemainIsolated() {
        val (memory, _) = coordinator()
        memory.remember(MemoryWriteRequest(MemoryDomain.PERSONAL, "profile", "A", "Private fact", explicitlyRequested = true, nowEpochMillis = 1))
        memory.remember(MemoryWriteRequest(MemoryDomain.KNOWLEDGE, "general", "A", "Public fact", nowEpochMillis = 1))
        assertEquals(1, memory.search(MemorySearchRequest("fact", setOf(MemoryDomain.KNOWLEDGE))).size)
        assertEquals(2L, memory.count())
        assertEquals(1L, memory.count(MemoryDomain.PERSONAL))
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
        assertFalse(memory.delete(saved.record.id))
        assertTrue(memory.delete(saved.record.id, explicitlyConfirmed = true))
        assertEquals(0L, repository.count())
        assertFalse(repository.delete(saved.record.id))
    }

}
