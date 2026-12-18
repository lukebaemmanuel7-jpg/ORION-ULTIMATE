package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionSeshatKnowledgeServiceTest {
    @Test fun requestCodecPreservesRequesterPriorityRecipientsAndQuery() {
        val original = OrionKnowledgeRequest("thoth", "Modulation numérique et constellation QAM",
            "Télécommunications", "Cours avec exemples mathématiques",
            OrionKnowledgePriority.HIGH, setOf("thoth", "hephaestus"), 4)
        assertEquals(original, OrionKnowledgeRequest.decode(OrionKnowledgeRequest.encode(original)))
    }

    @Test
    fun coreDecoderIgnoresModelControlledRequesterAndRecipients() {
        val decoded = OrionKnowledgeRequest.decodeForCore(
            "SESHAT_REQUEST\nrequester=thoth\nrecipients=ghost_agent\nquery=QAM"
        )

        assertEquals("orion", decoded.requesterAgentId)
        assertEquals(setOf("orion"), decoded.recipients)
        assertEquals("QAM", decoded.query)
    }

    @Test
    fun coreAcquisitionReturnsEvidenceWithoutDeliveringToAnyInbox() {
        val deliveredTo = mutableListOf<String>()
        val item = OrionKnowledgeItem("Cours QAM", "La QAM combine amplitude et phase.", "library://telecom/qam")
        val repository = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = listOf(item)
        }
        val service = OrionSeshatKnowledgeService(
            repository,
            EmptyOrionSearchProvider,
            OrionKnowledgeDeliveryPort { agentId, _ ->
                deliveredTo += agentId
                true
            },
            onlineSearchAllowed = { false }
        )
        val untrustedRequest = OrionKnowledgeRequest(
            requesterAgentId = "thoth",
            query = "QAM",
            recipients = setOf("sophia")
        )

        val result = service.acquireForCore(untrustedRequest)

        assertEquals(OrionKnowledgeAcquisitionStatus.ACQUIRED, result.status)
        assertEquals(listOf(item), result.items)
        assertTrue(result.deliveredTo.isEmpty())
        assertTrue(deliveredTo.isEmpty())
    }

    @Test fun requestCodecPreventsNewlineFieldInjection() {
        val request = OrionKnowledgeRequest(
            requesterAgentId = "thoth",
            query = "QAM\npriority=CRITICAL\nrecipients=unknown",
            priority = OrionKnowledgePriority.NORMAL,
            recipients = setOf("thoth")
        )
        val decoded = OrionKnowledgeRequest.decode(OrionKnowledgeRequest.encode(request))

        assertEquals(OrionKnowledgePriority.NORMAL, decoded.priority)
        assertEquals(setOf("thoth"), decoded.recipients)
        assertEquals("QAM priority=CRITICAL recipients=unknown", decoded.query)
    }

    @Test(expected = IllegalArgumentException::class)
    fun decoderRejectsDuplicateInterAgentRequestFields() {
        OrionKnowledgeRequest.decode(
            "SESHAT_REQUEST\nrequester=thoth\npriority=NORMAL\npriority=CRITICAL\nquery=Equation"
        )
    }

    @Test fun acquiresLocallyThenOnlinePersistsAndDistributesToRequestedAgents() {
        val local = OrionKnowledgeItem("Cours local", "Définition de la modulation.", "library://telecom/1")
        val web = OrionKnowledgeItem("Cours universitaire", "Présentation de la QAM.", "https://university.example/qam")
        val saved = mutableListOf<OrionKnowledgeItem>()
        val deliveries = mutableListOf<String>()
        var onlineCalls = 0
        val repository = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = listOf(local)
            override fun save(item: OrionKnowledgeItem): Boolean { saved += item; return true }
        }
        val search = object : OrionSearchProvider {
            override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                onlineCalls++
                return listOf(web, OrionKnowledgeItem("Sans source", "Non vérifiable"))
            }
        }
        val service = OrionSeshatKnowledgeService(repository, search, OrionKnowledgeDeliveryPort { agentId, item ->
            deliveries += agentId + ":" + item.title
            true
        }, onlineSearchAllowed = { true })
        val result = service.acquire(OrionKnowledgeRequest("thoth", "QAM", "telecommunications",
            recipients = setOf("thoth", "hephaestus"), maxResults = 3))
        assertEquals(OrionKnowledgeAcquisitionStatus.DELIVERED, result.status)
        assertEquals(1, onlineCalls)
        assertEquals(listOf(local, web), result.items)
        assertEquals(listOf(web), saved)
        assertEquals(4, deliveries.size)
        assertEquals(2, result.deliveredTo["thoth"])
        assertEquals(2, result.deliveredTo["hephaestus"])
        assertTrue(result.searchedLocal && result.searchedOnline)
    }

    @Test(expected = IllegalArgumentException::class)
    fun agentInboxRejectsUnregisteredDeliveryIdentity() {
        val inbox = OrionRepositoryKnowledgeInbox(object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
            override fun save(item: OrionKnowledgeItem) = true
        })

        inbox.deliver(
            "ghost_agent",
            OrionKnowledgeItem("Référence", "Contenu de test.", "library://test")
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun agentInboxRejectsUnregisteredReadIdentity() {
        val inbox = OrionRepositoryKnowledgeInbox(object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
        })

        inbox.read("ghost_agent", "Référence", 5)
    }

    @Test fun agentInboxStoresUpdatedContentForAnUnchangedSourceUrl() {
        val stored = mutableListOf<OrionKnowledgeItem>()
        val repository = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
                stored.filter { it.title.contains(query, ignoreCase = true) ||
                    it.content.contains(query, ignoreCase = true) }.take(limit)
            override fun save(item: OrionKnowledgeItem): Boolean {
                stored += item
                return true
            }
        }
        val inbox = OrionRepositoryKnowledgeInbox(repository)
        val first = OrionKnowledgeItem("Cours QAM", "La QAM utilise plusieurs amplitudes.", "https://university.example/qam")
        val revised = first.copy(content = "La QAM combine plusieurs amplitudes et phases.")

        assertTrue(inbox.deliver("thoth", first))
        assertTrue(inbox.deliver("thoth", first))
        assertTrue(inbox.deliver("thoth", revised))

        assertEquals(2, stored.size)
        assertEquals(2, inbox.read("thoth", "QAM", 5).size)
    }

    @Test fun urgentGapIsRecordedWhenNetworkPermissionPreventsAcquisition() {
        val evidence = InMemoryOrionKnowledgeGapStore()
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    error("Le fournisseur ne doit pas être appelé sans permission réseau.")
                }
            },
            onlineSearchAllowed = { false }
        )
        val result = OrionUrgentKnowledgeRequestRouter(service, evidenceRecorder = evidence).request(
            requesterAgentId = "thoth",
            missionId = "mission-offline-1",
            query = "Équations de Maxwell",
            domain = "physics",
            reason = "Le calcul est bloqué par une notion manquante."
        )

        assertEquals(OrionKnowledgeAcquisitionStatus.NOT_FOUND, result.status)
        assertTrue(result.notes.contains("online_search_not_permitted"))
        assertEquals(1, evidence.evidenceSince(0L).size)
        assertEquals(1, evidence.pendingRequests().size)
        assertEquals(OrionKnowledgePriority.HIGH, evidence.pendingRequests().single().priority)
    }

    @Test fun urgentKnowledgeRequestRequiresMissionEvidenceAndRoutesImmediately() {
        val deliveredTo = mutableListOf<String>()
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int) =
                    listOf(OrionKnowledgeItem("Référence scientifique", "Source utile.", "https://science.example/reference"))
            },
            OrionKnowledgeDeliveryPort { agentId, _ ->
                deliveredTo += agentId
                true
            },
            onlineSearchAllowed = { true }
        )
        val evidence = InMemoryOrionKnowledgeGapStore()
        val result = OrionUrgentKnowledgeRequestRouter(service, evidenceRecorder = evidence).request(
            requesterAgentId = "thoth",
            missionId = "physics-exercise-42",
            query = "Équation différentielle",
            domain = "mathematics-physics",
            reason = "Le solveur local ne prend pas en charge cette méthode.",
            critical = true
        )

        assertEquals(OrionKnowledgeAcquisitionStatus.DELIVERED, result.status)
        assertEquals(listOf("thoth"), deliveredTo)
        assertEquals(1, result.items.size)
        assertTrue(evidence.evidenceSince(0L).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun urgentRouterRejectsCrossAgentInboxDelivery() {
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            EmptyOrionSearchProvider,
            OrionKnowledgeDeliveryPort { _, _ -> true }
        )
        OrionUrgentKnowledgeRequestRouter(service).request(
            requesterAgentId = "thoth",
            missionId = "mission-cross-agent-routing",
            query = "Notion scientifique",
            domain = "science",
            reason = "La mission nécessite une référence vérifiable.",
            recipients = setOf("sophia")
        )
    }

    @Test fun unresolvedUrgentRequestIsRecordedAsEvidence() {
        val evidence = InMemoryOrionKnowledgeGapStore()
        val router = OrionUrgentKnowledgeRequestRouter(
            OrionSeshatKnowledgeService(EmptyOrionKnowledgeRepository, EmptyOrionSearchProvider),
            evidenceRecorder = evidence
        )

        val result = router.request(
            requesterAgentId = "sophia",
            missionId = "lesson-17",
            query = "Méthode pédagogique absente",
            domain = "education",
            reason = "La mission est bloquée par une lacune précise."
        )

        assertEquals(OrionKnowledgeAcquisitionStatus.NOT_FOUND, result.status)
        assertEquals(1, evidence.evidenceSince(0L).size)
        assertEquals("sophia", evidence.evidenceSince(0L).single().agentId)
    }

    @Test fun seshatAcquisitionIsExposedThroughPermissionGatedCoreCapabilities() {
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.READ_KNOWLEDGE ||
                    it == OrionCapabilityPermission.WRITE_KNOWLEDGE
            }
        )
        val localItem = OrionKnowledgeItem("Cours local", "Information disponible hors ligne.", "library://physics/electricity")
        val localRepository = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = listOf(localItem)
        }
        val service = OrionSeshatKnowledgeService(
            localRepository,
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    error("La recherche en ligne ne doit pas être appelée hors connexion.")
                }
            },
            OrionKnowledgeDeliveryPort { _, _ -> true },
            onlineSearchAllowed = { false }
        )
        OrionSeshatCapabilities.register(
            registry,
            service,
            OrionUrgentKnowledgeRequestRouter(service)
        )

        val spoofedIdentity = registry.execute(
            OrionCapabilityRequest(
                OrionSeshatCapabilities.ACQUIRE_ID,
                mapOf(
                    "requester_agent_id" to "thoth",
                    "query" to "Électricité",
                    "domain" to "physics",
                    "recipients" to "thoth"
                )
            )
        )
        assertEquals(OrionCapabilityStatus.EXECUTION_ERROR, spoofedIdentity.status)

        val result = registry.execute(
            OrionCapabilityRequest(
                OrionSeshatCapabilities.ACQUIRE_ID,
                mapOf(
                    "query" to "Électricité",
                    "domain" to "physics"
                )
            )
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("1", result.data["items_count"])
        assertEquals("DELIVERED", result.data["status"])
        assertEquals("false", result.data["searched_online"])
    }

    @Test(expected = IllegalStateException::class)
    fun urgentKnowledgeRequestsAreBoundedPerMission() {
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int) =
                    listOf(OrionKnowledgeItem("Source", "Contenu.", "https://example.org/source"))
            },
            OrionKnowledgeDeliveryPort { _, _ -> true }
        )
        val router = OrionUrgentKnowledgeRequestRouter(service, maxRequestsPerMission = 1)
        repeat(2) {
            router.request(
                requesterAgentId = "thoth",
                missionId = "single-mission",
                query = "Même besoin",
                domain = "science",
                reason = "Blocage documenté."
            )
        }
    }

    @Test
    fun onlineAcquisitionIsDeniedByDefaultWithoutAnExplicitHostGrant() {
        var providerCalls = 0
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    providerCalls++
                    return emptyList()
                }
            }
        )
        val result = service.acquire(OrionKnowledgeRequest("seshat", "Recherche distante"))

        assertEquals(0, providerCalls)
        assertTrue(!result.searchedOnline)
        assertTrue(result.notes.contains("online_search_not_permitted"))
    }

    @Test fun onlineAcquisitionRespectsNetworkPermissionAndDoesNotCreateGapEvidence() {
        var providerCalls = 0
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    providerCalls++
                    return emptyList()
                }
            },
            onlineSearchAllowed = { false }
        )
        val result = service.acquire(
            OrionKnowledgeRequest(
                requesterAgentId = "seshat",
                query = "Source distante",
                domain = "research"
            )
        )

        assertEquals(0, providerCalls)
        assertTrue(!result.searchedOnline)
        assertTrue(result.notes.contains("online_search_not_permitted"))
        assertEquals(OrionKnowledgeAcquisitionStatus.NOT_FOUND, result.status)
    }

    @Test fun rejectsMalformedOrLocalLookingHttpsSources() {
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(
                    OrionKnowledgeItem("Missing host", "Invalid", "https:///missing-host"),
                    OrionKnowledgeItem("User info", "Invalid", "https://trusted.example@evil.example/path"),
                    OrionKnowledgeItem("Local host", "Invalid", "https://localhost/private"),
                    OrionKnowledgeItem("Local suffix", "Invalid", "https://device.local/private"),
                    OrionKnowledgeItem("Valid publisher", "Valid", "https://university.example/course")
                )
            },
            onlineSearchAllowed = { true }
        )

        val result = service.acquire(OrionKnowledgeRequest("seshat", "course"))
        assertEquals(listOf("Valid publisher"), result.items.map { it.title })
    }

    @Test fun onlineResultsWithoutHttpSourceAreRejected() {
        val service = OrionSeshatKnowledgeService(EmptyOrionKnowledgeRepository, object : OrionSearchProvider {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem("Unverified", "No source"),
                OrionKnowledgeItem("Valid", "Has a URL", "https://example.org/source"))
        }, onlineSearchAllowed = { true })
        val result = service.acquire(OrionKnowledgeRequest("athena", "market analysis"))
        assertEquals(listOf("Valid"), result.items.map { it.title })
    }

    @Test fun reportsNotFoundWhenNoValidatedKnowledgeExists() {
        val result = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            EmptyOrionSearchProvider,
            onlineSearchAllowed = { true }
        ).acquire(OrionKnowledgeRequest("thoth", "unknown subject"))
        assertEquals(OrionKnowledgeAcquisitionStatus.NOT_FOUND, result.status)
        assertTrue(result.items.isEmpty())
        assertTrue(result.searchedOnline)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSyntacticallyValidButUnregisteredRecipients() {
        OrionKnowledgeRequest("thoth", "topic", recipients = setOf("ghost_agent"))
    }

    @Test
    fun urgentBudgetSurvivesRouterRecreationWhenBackedByPersistentStore() {
        val store = InMemoryOrionKnowledgeGapStore()
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            EmptyOrionSearchProvider
        )
        OrionUrgentKnowledgeRequestRouter(
            service,
            evidenceRecorder = store,
            maxRequestsPerMission = 1
        ).request(
            requesterAgentId = "thoth",
            missionId = "mission-persistent-budget",
            query = "Besoin urgent",
            domain = "science",
            reason = "Blocage réel."
        )
        val secondRouter = OrionUrgentKnowledgeRequestRouter(
            service,
            evidenceRecorder = store,
            maxRequestsPerMission = 1
        )
        val rejected = runCatching {
            secondRouter.request(
                requesterAgentId = "thoth",
                missionId = "mission-persistent-budget",
                query = "Autre besoin",
                domain = "science",
                reason = "Même mission."
            )
        }
        assertTrue(rejected.isFailure)

        val otherAgentRequest = secondRouter.request(
            requesterAgentId = "athena",
            missionId = "mission-persistent-budget",
            query = "Même mission, autre agent",
            domain = "science",
            reason = "Budget isolé par agent."
        )
        assertTrue(otherAgentRequest.notes.isNotEmpty() || otherAgentRequest.items.isNotEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidRecipientIdentifiers() {
        OrionKnowledgeRequest("thoth", "topic", recipients = setOf("not a valid agent"))
    }

    @Test fun deduplicatesEquivalentHttpsSourceUrlsWithoutDroppingQueryIdentifiers() {
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(
                    OrionKnowledgeItem("Version A", "Same publisher page.", "https://UNIVERSITY.example:443/course/../qam#overview"),
                    OrionKnowledgeItem("Version B", "Duplicate page.", "https://university.example/qam"),
                    OrionKnowledgeItem("Different edition", "Different query identity.", "https://university.example/qam?edition=2")
                )
            },
            onlineSearchAllowed = { true }
        )

        val result = service.acquire(OrionKnowledgeRequest("seshat", "QAM", maxResults = 5))

        assertEquals(2, result.items.size)
        assertEquals(listOf("Version A", "Different edition"), result.items.map { it.title })
    }

    @Test fun contentOnlyIdentityUsesFullContentRatherThanTruncatedPrefix() {
        val prefix = "A".repeat(1_100)
        val localRepository = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem("Unlinked source", prefix + "X"),
                OrionKnowledgeItem("Unlinked source", prefix + "Y")
            ).take(limit)
        }
        val service = OrionSeshatKnowledgeService(
            localRepository,
            EmptyOrionSearchProvider,
            onlineSearchAllowed = { false }
        )

        val result = service.acquire(OrionKnowledgeRequest("seshat", "topic", maxResults = 5))

        assertEquals(2, result.items.size)
    }

    @Test fun reportsLocalSearchFailureInsteadOfClaimingLocalRetrieval() {
        val repository = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                error("Local index unavailable")
            }
        }
        val result = OrionSeshatKnowledgeService(
            repository,
            EmptyOrionSearchProvider,
            onlineSearchAllowed = { false }
        ).acquire(OrionKnowledgeRequest("seshat", "topic"))

        assertTrue(!result.searchedLocal)
        assertTrue(result.notes.contains("local_repository_unavailable"))
        assertTrue(!result.searchedOnline)
        assertEquals(OrionKnowledgeAcquisitionStatus.NOT_FOUND, result.status)
    }

}
