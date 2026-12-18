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
        personalMemoryEnabled: () -> Boolean = { true },
        universalCoordinator: UniversalMemoryCoordinator? = null
    ): OrionCapabilityRegistry {
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker { allow },
            confirmationVerifier = authority
        )
        val result = OrionMemoryCapabilities.register(
            registry, store, store,
            universalCoordinator = universalCoordinator,
            personalMemoryEnabled = personalMemoryEnabled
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


    @Test
    fun genericMemorySearchCannotReadTaskOrKnowledgeDomains() {
        val store = MemoryStore()
        val universalRepository = InMemoryUniversalMemoryRepository()
        val coordinator = UniversalMemoryCoordinator(universalRepository) { true }
        coordinator.remember(
            MemoryWriteRequest(
                domain = MemoryDomain.PERSONAL,
                category = "preference",
                subject = "Langue",
                content = "Préférence français",
                explicitlyRequested = true,
                nowEpochMillis = 10
            )
        )
        coordinator.remember(
            MemoryWriteRequest(
                domain = MemoryDomain.TASK,
                category = "project",
                subject = "Projet ORION",
                content = "Planning confidentiel",
                nowEpochMillis = 20
            )
        )
        coordinator.remember(
            MemoryWriteRequest(
                domain = MemoryDomain.KNOWLEDGE,
                category = "science",
                subject = "Physique",
                content = "Connaissance générale",
                nowEpochMillis = 30
            )
        )
        val registry = registry(store, universalCoordinator = coordinator)
        val result = registry.execute(
            OrionCapabilityRequest(
                OrionMemoryCapabilities.SEARCH_ID,
                mapOf("query" to "ORION")
            )
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("0", result.data["count"])

        val knowledgeResult = registry.execute(
            OrionCapabilityRequest(
                OrionMemoryCapabilities.SEARCH_ID,
                mapOf("query" to "science")
            )
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, knowledgeResult.status)
        assertEquals("0", knowledgeResult.data["count"])

        val personalResult = registry.execute(
            OrionCapabilityRequest(
                OrionMemoryCapabilities.SEARCH_ID,
                mapOf("query" to "français")
            )
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, personalResult.status)
        assertEquals("1", personalResult.data["count"])
        assertTrue(personalResult.data["item_0_content"]!!.contains("français"))
    }

}
