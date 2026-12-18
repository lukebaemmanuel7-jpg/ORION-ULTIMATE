package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionCoreConversationOrchestrationTest {
    @Test
    fun retrievesConversationMemoryAndKnowledgeBeforeCallingModel() {
        var captured: OrionModelRequest? = null
        val saved = mutableListOf<OrionKnowledgeItem>()
        val memory = OrionKnowledgeItem("Préférence", "Répondre en français", "memory://preference")
        val local = OrionKnowledgeItem("Note locale", "Contenu local", "data://note")
        val online = OrionKnowledgeItem("Source web", "Information vérifiée à examiner", "https://example.org/source")

        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    captured = request
                    return OrionModelResult("Réponse consolidée", "test-provider", "test-model")
                }
            },
            memoryRepository = object : OrionMemoryRepository {
                override fun search(query: String, limit: Int) = listOf(memory)
            },
            knowledgeRepository = object : OrionKnowledgeRepository {
                override fun search(query: String, limit: Int) = listOf(local)
                override fun save(item: OrionKnowledgeItem): Boolean {
                    saved += item
                    return true
                }
            },
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(online).take(limit)
            },
            onlineSearchAllowed = { true }
        )

        val previous = listOf(OrionConversationTurn(OrionTurnRole.USER, "Contexte antérieur"))
        val reply = core.respond("Explique ce sujet en détail", previous)

        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertEquals("Réponse consolidée", reply.text)
        assertEquals(listOf(memory), captured?.memories)
        assertEquals(previous, captured?.conversation)
        assertEquals(listOf(local, online), captured?.knowledge)
        assertEquals(listOf(online), saved)
        assertEquals(listOf(local, online), reply.references)
    }

    @Test
    fun coreBoundsRetrievedMemoryAndRejectsMalformedOnlineSources() {
        var captured: OrionModelRequest? = null
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    captured = request
                    return OrionModelResult("Contexte vérifié.", "test-provider")
                }
            },
            memoryRepository = object : OrionMemoryRepository {
                override fun search(query: String, limit: Int) = listOf(
                    OrionKnowledgeItem("   ", "Contenu sans titre"),
                    OrionKnowledgeItem("Mémoire", "x".repeat(8_000), "memory://long")
                )
            },
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(
                    OrionKnowledgeItem("URL mal formée", "Ne doit pas entrer", "https:///missing-host"),
                    OrionKnowledgeItem("Source valide", "Contenu utile", "https://university.example/topic")
                ).take(limit)
            },
            onlineSearchAllowed = { true }
        )

        val reply = core.respond("Explique ce sujet avec des références", emptyList())

        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertEquals(1, captured?.memories?.size)
        assertEquals(4_000, captured?.memories?.single()?.content?.length)
        assertEquals(listOf("Source valide"), captured?.knowledge?.map { it.title })
        assertEquals(listOf("Source valide"), reply.references.map { it.title })
    }

    @Test
    fun chatRoutesExplicitCalculationToThothBeforeGenericModel() {
        var modelCalls = 0
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    modelCalls++
                    return OrionModelResult("Réponse générique.", "test-provider")
                }
            },
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = OrionMasterAgent(specialists)
        )

        val reply = core.respond("Calcule 2 + 2", emptyList())

        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertTrue(reply.text.contains("4"))
        assertEquals("orion-master-agent", reply.provider)
        assertEquals(0, modelCalls)
    }

    @Test
    fun chatRoutesTeachingRequestsToPedagogySpecialist() {
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? =
                    OrionModelResult("Cours structuré avec exercice.", "test-provider")
            },
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = OrionMasterAgent(specialists)
        )

        val reply = core.respond("Prépare un cours de physique.", emptyList())

        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertEquals("Cours structuré avec exercice.", reply.text)
        assertEquals("orion-master-agent", reply.provider)
    }

    @Test
    fun unavailableModelReturnsHonestFallbackAfterRetrieval() {
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) =
                    listOf(OrionKnowledgeItem("Source", "Donnée", "https://example.org"))
            },
            onlineSearchAllowed = { true }
        )

        val reply = core.respond("Recherche une information récente", emptyList())

        assertEquals(OrionReplyState.MODEL_UNAVAILABLE, reply.state)
        assertTrue(reply.text.contains("aucun modèle"))
        assertEquals(1, reply.references.size)
    }

    @Test
    fun conversationalOnlineSearchIsDeniedByDefaultAndWhenPermissionCheckFails() {
        var providerCalls = 0
        val provider = object : OrionSearchProvider {
            override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                providerCalls++
                return listOf(OrionKnowledgeItem("Remote", "Should not be fetched.", "https://example.org"))
            }
        }
        val denied = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) = OrionModelResult("Local answer.", "test")
            },
            searchProvider = provider
        )
        denied.respond("Recherche une information récente", emptyList())
        assertEquals(0, providerCalls)

        val permissionFailure = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) = OrionModelResult("Local answer.", "test")
            },
            searchProvider = provider,
            onlineSearchAllowed = { error("permission state unavailable") }
        )
        permissionFailure.respond("Recherche une autre information récente", emptyList())
        assertEquals(0, providerCalls)
    }

    @Test
    fun coreRecordsOnlyEvidenceBackedSeshatKnowledgeGaps() {
        val gaps = InMemoryOrionKnowledgeGapStore()
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = UnavailableOrionModelGateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = OrionMasterAgent(specialists),
            knowledgeGapRecorder = gaps
        )

        val reply = core.respond("Recherche une documentation sur un sujet absent.", emptyList())

        assertEquals(OrionReplyState.MODEL_UNAVAILABLE, reply.state)
        val evidence = gaps.evidenceSince(0L)
        assertEquals(1, evidence.size)
        assertEquals(OrionBuiltInSpecialists.SESHAT, evidence.single().agentId)
        assertTrue(evidence.single().signal.reason.contains("Aucune connaissance"))
    }

    @Test
    fun successfulGenericFallbackDoesNotCreateAFalseWeeklyKnowledgeRequest() {
        val gaps = InMemoryOrionKnowledgeGapStore()
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest) =
                OrionModelResult("Réponse générale suffisante.", "test-provider")
        }
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = gateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val core = OrionCore(
            modelGateway = gateway,
            masterAgent = OrionMasterAgent(specialists),
            knowledgeGapRecorder = gaps
        )

        val reply = core.respond("Recherche une documentation sur un sujet absent.", emptyList())

        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertTrue(gaps.evidenceSince(0L).isEmpty())
        assertTrue(gaps.listRequests().isEmpty())
    }

    @Test
    fun failedSeshatFallbackIsRoutedThroughCoreMasterAgent() {
        var seshatCalls = 0
        var conversationCalls = 0
        val master = OrionMasterAgent(
            specialists = mapOf(
                OrionBuiltInSpecialists.SESHAT to OrionSpecialistAgent {
                    seshatCalls++
                    OrionAgentTaskOutcome(
                        success = false,
                        content = "Aucune source exploitable.",
                        retryable = false
                    )
                },
                OrionBuiltInSpecialists.CONVERSATION to OrionSpecialistAgent {
                    conversationCalls++
                    OrionAgentTaskOutcome(
                        success = true,
                        content = "Réponse générale contrôlée."
                    )
                }
            )
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = master
        )

        val reply = core.respond("Recherche une documentation sur un sujet absent.", emptyList())

        assertEquals(1, seshatCalls)
        assertEquals(1, conversationCalls)
        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertTrue(reply.text.contains("non sourcée"))
        assertTrue(reply.text.contains("Réponse générale contrôlée."))
        assertEquals("orion-master-agent", reply.provider)
    }

    @Test
    fun modelFailureIsReportedAndDoesNotPretendToHaveAnswered() {
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    throw IllegalStateException("provider unavailable")
                }
            }
        )

        val reply = core.respond("Aide-moi à comprendre", emptyList())

        assertEquals(OrionReplyState.PROVIDER_ERROR, reply.state)
        assertFalse(reply.text.isBlank())
        assertTrue(reply.text.contains("erreur"))
    }

    @Test
    fun emptyMessageDoesNotInvokeRetrievalOrModel() {
        var calls = 0
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    calls++
                    return null
                }
            },
            memoryRepository = object : OrionMemoryRepository {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    calls++
                    return emptyList()
                }
            }
        )

        val reply = core.respond("   ", emptyList())

        assertEquals(OrionReplyState.EMPTY_INPUT, reply.state)
        assertEquals(0, calls)
    }

    @Test
    fun missionExecutionFailsClosedWhenDurableJournalIsNotConfigured() {
        var specialistCalls = 0
        val master = OrionMasterAgent(
            specialists = mapOf(
                "worker" to OrionSpecialistAgent {
                    specialistCalls++
                    OrionAgentTaskOutcome(success = true, content = "Mission exécutée.")
                }
            )
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = master
        )

        val result = core.orchestrateMission(
            originalRequest = "Mission nécessitant une reprise durable",
            plan = OrionAgentPlan(
                listOf(OrionAgentTask("step-1", "worker", "Exécuter l'étape"))
            )
        )

        assertFalse(result?.success ?: true)
        assertEquals("mission_journal_unavailable", result?.errorCode)
        assertEquals(0, specialistCalls)
    }


    @Test
    fun missionExecutionPersistsRunningAndCompletedCheckpoints() {
        val checkpoints = mutableListOf<OrionMissionCheckpoint>()
        val journal = object : OrionMissionJournal {
            override fun save(checkpoint: OrionMissionCheckpoint): Boolean {
                checkpoints += checkpoint
                return true
            }
            override fun load(missionId: String): OrionMissionCheckpoint? =
                checkpoints.lastOrNull { it.missionId == missionId }
            override fun list(limit: Int): List<OrionMissionCheckpoint> = checkpoints.take(limit)
            override fun delete(missionId: String): Boolean =
                checkpoints.removeAll { it.missionId == missionId }
        }
        val master = OrionMasterAgent(
            specialists = mapOf(
                "worker" to OrionSpecialistAgent {
                    OrionAgentTaskOutcome(success = true, content = "Étape validée.")
                }
            )
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = master,
            missionJournal = journal
        )

        val result = core.orchestrate(
            originalRequest = "Mission persistante",
            plan = OrionAgentPlan(
                listOf(OrionAgentTask("step-1", "worker", "Exécuter l'étape"))
            )
        )

        assertTrue(result?.success == true)
        assertTrue(checkpoints.any { it.state == OrionMissionState.RUNNING })
        assertEquals(OrionMissionState.COMPLETED, checkpoints.last().state)
        assertEquals(OrionMissionTaskState.SUCCESS, checkpoints.last().tasks.single().state)
    }


    @Test
    fun durableMissionCanBeCancelledThroughPublicCoreApiAndPersistsCancelledState() {
        val started = java.util.concurrent.CountDownLatch(1)
        val checkpoints = java.util.Collections.synchronizedList(mutableListOf<OrionMissionCheckpoint>())
        val journal = object : OrionMissionJournal {
            override fun save(checkpoint: OrionMissionCheckpoint): Boolean {
                checkpoints += checkpoint
                return true
            }
            override fun load(missionId: String): OrionMissionCheckpoint? =
                checkpoints.lastOrNull { it.missionId == missionId }
            override fun list(limit: Int): List<OrionMissionCheckpoint> = checkpoints.take(limit)
            override fun delete(missionId: String): Boolean =
                checkpoints.removeAll { it.missionId == missionId }
        }
        val master = OrionMasterAgent(
            specialists = mapOf(
                "worker" to OrionSpecialistAgent {
                    started.countDown()
                    try {
                        Thread.sleep(5_000)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    OrionAgentTaskOutcome(success = true, content = "Résultat tardif.")
                }
            )
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = master,
            missionJournal = journal
        )
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val execution = executor.submit<OrionMasterAgentResult?> {
                core.orchestrateMission(
                    originalRequest = "Mission annulable",
                    missionId = "mission-cancel-core",
                    plan = OrionAgentPlan(
                        listOf(OrionAgentTask("step-1", "worker", "Effectuer une opération longue"))
                    )
                )
            }
            assertTrue("Le spécialiste doit avoir démarré", started.await(2, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue("Le CORE doit accepter l'annulation active", core.cancelMission("mission-cancel-core"))
            val result = execution.get(3, java.util.concurrent.TimeUnit.SECONDS)
            assertFalse(result?.success ?: true)
            assertEquals("mission_cancelled", result?.errorCode)
            assertEquals(OrionMissionState.CANCELLED, journal.load("mission-cancel-core")?.state)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun coreRejectsDuplicateActiveMissionIdentifiers() {
        val started = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val journal = object : OrionMissionJournal {
            private val values = mutableMapOf<String, OrionMissionCheckpoint>()
            override fun save(checkpoint: OrionMissionCheckpoint): Boolean {
                values[checkpoint.missionId] = checkpoint
                return true
            }
            override fun load(missionId: String): OrionMissionCheckpoint? = values[missionId]
            override fun list(limit: Int): List<OrionMissionCheckpoint> = values.values.take(limit)
            override fun delete(missionId: String): Boolean = values.remove(missionId) != null
        }
        val master = OrionMasterAgent(
            specialists = mapOf(
                "worker" to OrionSpecialistAgent {
                    started.countDown()
                    release.await(2, java.util.concurrent.TimeUnit.SECONDS)
                    OrionAgentTaskOutcome(success = true, content = "OK")
                }
            )
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = master,
            missionJournal = journal
        )
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val first = executor.submit<OrionMasterAgentResult?> {
                core.orchestrateMission(
                    "Mission unique",
                    OrionAgentPlan(listOf(OrionAgentTask("step-1", "worker", "Travail"))),
                    missionId = "mission-duplicate-core"
                )
            }
            assertTrue(started.await(2, java.util.concurrent.TimeUnit.SECONDS))
            val duplicate = core.orchestrateMission(
                "Mission dupliquée",
                OrionAgentPlan(listOf(OrionAgentTask("step-1", "worker", "Autre travail"))),
                missionId = "mission-duplicate-core"
            )
            assertEquals("mission_already_active", duplicate?.errorCode)
            release.countDown()
            assertTrue(first.get(3, java.util.concurrent.TimeUnit.SECONDS)?.success == true)
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun approvedMcpServerIsExposedOnlyThroughCoreCapabilityRegistry() {
        var transportCalls = 0
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            capabilityRegistry = registry
        )
        val registered = core.registerApprovedMcpServer(
            OrionMcpServerDefinition("approved", listOf(OrionMcpToolDefinition("lookup", "Recherche"))),
            OrionMcpTransport { _, _, arguments, _ ->
                transportCalls++
                mapOf("answer" to (arguments["query"] ?: "vide"))
            }
        )
        assertEquals(listOf("mcp.approved.lookup"), registered.registeredCapabilityIds)
        val result = core.executeCapability(
            OrionCapabilityRequest("mcp.approved.lookup", mapOf("query" to "ORION"))
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("ORION", result.data["answer"])
        assertEquals(1, transportCalls)
    }

}
