package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionMemoryCapabilitiesTest {
    private class MemoryStore : OrionMemoryRepository, OrionStructuredMemoryWriter {
        val hits = mutableListOf<OrionKnowledgeItem>()
        val writes = mutableListOf<OrionMemoryFact>()
        var nextRelation = OrionMemoryRelation.NEW
        var conflicts = emptyList<String>()

        override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
            hits.filter { (it.title + " " + it.content).contains(query, true) }.take(limit)

        override fun remember(
            subject: String,
            predicate: String,
            value: String,
            content: String,
            source: String,
            confidence: Double,
            tags: Set<String>
        ): OrionMemoryWriteResult {
            val fact = OrionMemoryFact(
                subject = subject,
                predicate = predicate,
                value = value,
                content = content,
                source = source,
                createdAtMillis = 123L,
                confidence = confidence,
                tags = tags
            )
            writes += fact
            return OrionMemoryWriteResult(nextRelation, fact, conflicts)
        }
    }

    private fun registry(
        store: MemoryStore,
        allow: Boolean = true,
        authority: OrionActionConfirmationAuthority = OrionActionConfirmationAuthority(),
        personalMemoryEnabled: () -> Boolean = { true }
    ): OrionCapabilityRegistry {
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker { allow },
            confirmationVerifier = authority
        )
        val result = OrionMemoryCapabilities.register(
            registry, store, store, personalMemoryEnabled = personalMemoryEnabled
        )
        assertTrue(result.first)
        assertTrue(result.second)
        return registry
    }

    @Test
    fun memorySearchUsesTheConnectedRepository() {
        val store = MemoryStore().apply {
            hits += OrionKnowledgeItem("Préférence", "Réponse en français", "memory://preference")
        }
        val result = registry(store).execute(
            OrionCapabilityRequest(
                OrionMemoryCapabilities.SEARCH_ID,
                mapOf("query" to "français")
            )
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("1", result.data["count"])
        assertEquals("Préférence", result.data["item_0_title"])
        assertEquals("memory://preference", result.data["item_0_source"])
    }

    @Test
    fun disabledPersonalMemoryHidesPersonalRecordsButKeepsKnowledgeSearchable() {
        val universalRepository = InMemoryUniversalMemoryRepository()
        val seedCoordinator = UniversalMemoryCoordinator(universalRepository) { true }
        val personal = seedCoordinator.remember(
            MemoryWriteRequest(
                domain = MemoryDomain.PERSONAL,
                category = "private",
                subject = "Secret personnel",
                content = "horaire confidentiel",
                explicitlyRequested = true,
                nowEpochMillis = 1L
            )
        )
        assertTrue(personal is MemoryWriteResult.Stored)
        val knowledge = seedCoordinator.remember(
            MemoryWriteRequest(
                domain = MemoryDomain.KNOWLEDGE,
                category = "reference",
                subject = "Guide public",
                content = "horaire public",
                nowEpochMillis = 2L
            )
        )
        assertTrue(knowledge is MemoryWriteResult.Stored)

        val store = MemoryStore()
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker { true },
            confirmationVerifier = OrionActionConfirmationAuthority()
        )
        val result = OrionMemoryCapabilities.register(
            registry,
            store,
            store,
            universalCoordinator = UniversalMemoryCoordinator(universalRepository) { false },
            personalMemoryEnabled = { false }
        )
        assertTrue(result.first)

        val privateSearch = registry.execute(
            OrionCapabilityRequest(
                OrionMemoryCapabilities.SEARCH_ID,
                mapOf("query" to "confidentiel")
            )
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, privateSearch.status)
        assertEquals("0", privateSearch.data["count"])

        val knowledgeSearch = registry.execute(
            OrionCapabilityRequest(
                OrionMemoryCapabilities.SEARCH_ID,
                mapOf("query" to "public")
            )
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, knowledgeSearch.status)
        assertEquals("1", knowledgeSearch.data["count"])
        assertTrue(knowledgeSearch.data["item_0_title"].orEmpty().contains("Guide public"))
    }

    @Test
    fun disabledPersonalMemoryFailsClosedForUnscopedLegacySearch() {
        val store = MemoryStore().apply {
            hits += OrionKnowledgeItem("Secret personnel", "horaire confidentiel", "legacy://private")
        }
        val result = registry(store, personalMemoryEnabled = { false }).execute(
            OrionCapabilityRequest(
                OrionMemoryCapabilities.SEARCH_ID,
                mapOf("query" to "confidentiel")
            )
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("0", result.data["count"])
    }

    @Test
    fun memoryWriteRequiresConfirmationAndReportsNewFact() {
        val store = MemoryStore()
        val authority = OrionActionConfirmationAuthority()
        val registry = registry(store, authority = authority)
        val request = OrionCapabilityRequest(
            OrionMemoryCapabilities.REMEMBER_ID,
            mapOf(
                "subject" to "Utilisateur",
                "predicate" to "préférence",
                "value" to "français",
                "content" to "Répondre en français",
                "source" to "conversation:user-explicit",
                "confidence" to "0.95",
                "tags" to "langue,préférence"
            )
        )

        assertEquals(OrionCapabilityStatus.CONFIRMATION_REQUIRED, registry.execute(request).status)
        assertTrue(store.writes.isEmpty())

        val token = authority.issueAfterUserApproval(request.capabilityId, request.arguments)
        val confirmed = registry.execute(request.copy(confirmationToken = token))
        assertEquals(OrionCapabilityStatus.SUCCESS, confirmed.status)
        assertEquals("new", confirmed.data["relation"])
        assertEquals(1, store.writes.size)
        assertEquals(setOf("langue", "préférence"), store.writes.single().tags)
    }

    @Test
    fun contradictionMetadataIsPreservedForCoreConsumers() {
        val store = MemoryStore().apply {
            nextRelation = OrionMemoryRelation.CONTRADICTION
            conflicts = listOf("existing-fact-1")
        }
        val authority = OrionActionConfirmationAuthority()
        val registry = registry(store, authority = authority)
        val request = OrionCapabilityRequest(
                OrionMemoryCapabilities.REMEMBER_ID,
                mapOf(
                    "subject" to "Utilisateur",
                    "predicate" to "préférence",
                    "value" to "anglais",
                    "content" to "Préférence mise à jour",
                    "source" to "conversation:user-explicit"
                )
            )
        val token = authority.issueAfterUserApproval(request.capabilityId, request.arguments)
        val result = registry.execute(request.copy(confirmationToken = token))

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("contradiction", result.data["relation"])
        assertEquals("existing-fact-1", result.data["conflicting_fact_ids"])
    }

    @Test
    fun permissionAndInvalidConfidenceAreRejected() {
        val store = MemoryStore()
        val denied = registry(store, allow = false).execute(
            OrionCapabilityRequest(
                OrionMemoryCapabilities.SEARCH_ID,
                mapOf("query" to "test")
            )
        )
        assertEquals(OrionCapabilityStatus.PERMISSION_DENIED, denied.status)

        val authority = OrionActionConfirmationAuthority()
        val invalidRegistry = registry(store, authority = authority)
        val invalidRequest = OrionCapabilityRequest(
                OrionMemoryCapabilities.REMEMBER_ID,
                mapOf(
                    "subject" to "User",
                    "predicate" to "fact",
                    "value" to "value",
                    "content" to "content",
                    "source" to "test",
                    "confidence" to "2.0"
                )
            )
        val invalidToken = authority.issueAfterUserApproval(
            invalidRequest.capabilityId, invalidRequest.arguments
        )
        val invalid = invalidRegistry.execute(invalidRequest.copy(confirmationToken = invalidToken))
        assertEquals(OrionCapabilityStatus.EXECUTION_ERROR, invalid.status)
        assertFalse(store.writes.isNotEmpty())
    }
    @Test
    fun personalMemorySettingBlocksWritesEvenAfterActionApproval() {
        val store = MemoryStore()
        val authority = OrionActionConfirmationAuthority()
        val registry = registry(
            store,
            authority = authority,
            personalMemoryEnabled = { false }
        )
        val request = OrionCapabilityRequest(
            OrionMemoryCapabilities.REMEMBER_ID,
            mapOf(
                "subject" to "Utilisateur",
                "predicate" to "préférence",
                "value" to "français",
                "content" to "Répondre en français",
                "source" to "conversation:user-explicit"
            )
        )
        val token = authority.issueAfterUserApproval(request.capabilityId, request.arguments)
        val result = registry.execute(request.copy(confirmationToken = token))

        assertEquals(OrionCapabilityStatus.EXECUTION_ERROR, result.status)
        assertTrue(store.writes.isEmpty())
    }

}
