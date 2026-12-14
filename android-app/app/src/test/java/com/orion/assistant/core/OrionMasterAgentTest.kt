package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class OrionMasterAgentTest {
    @Test
    fun executesDependenciesBeforeConsumersAndPassesTheirResults() {
        val order = mutableListOf<String>()
        val master = OrionMasterAgent(
            mapOf(
                "research" to OrionSpecialistAgent { context ->
                    order += context.task.id
                    OrionAgentTaskOutcome(true, "research result")
                },
                "writer" to OrionSpecialistAgent { context ->
                    order += context.task.id
                    val dependency = context.dependencyResults["research"]?.content
                    OrionAgentTaskOutcome(dependency == "research result", "final response")
                }
            )
        )

        val result = master.execute(
            "Prépare une synthèse",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("compose", "writer", "Rédiger", setOf("research")),
                    OrionAgentTask("research", "research", "Chercher")
                )
            )
        )

        assertTrue(result.success)
        assertEquals(listOf("research", "compose"), order)
        assertEquals(listOf("research", "compose"), result.executionOrder)
        assertEquals("final response", result.taskResults["compose"]?.content)
    }

    @Test
    fun passesOnlyTheMostRecentTwelveConversationTurnsToEachSpecialist() {
        var received: List<OrionConversationTurn> = emptyList()
        val master = OrionMasterAgent(
            mapOf("agent" to OrionSpecialistAgent { context ->
                received = context.conversation
                OrionAgentTaskOutcome(true, "context received")
            })
        )
        val history = (0 until 15).map { index ->
            OrionConversationTurn(
                role = if (index % 2 == 0) OrionTurnRole.USER else OrionTurnRole.ASSISTANT,
                content = "turn-$index"
            )
        }

        val result = master.execute(
            "Continue la conversation.",
            OrionAgentPlan(listOf(OrionAgentTask("continue", "agent", "Continue."))),
            conversation = history
        )

        assertTrue(result.success)
        assertEquals(12, received.size)
        assertEquals("turn-3", received.first().content)
        assertEquals("turn-14", received.last().content)
    }

    @Test
    fun retryableFailureIsRetriedAndThenSucceeds() {
        var attempts = 0
        val master = OrionMasterAgent(
            mapOf("agent" to OrionSpecialistAgent {
                attempts++
                if (attempts == 1) OrionAgentTaskOutcome(false, "", retryable = true)
                else OrionAgentTaskOutcome(true, "done")
            }),
            maxAttempts = 2
        )

        val result = master.execute(
            "request",
            OrionAgentPlan(listOf(OrionAgentTask("one", "agent", "execute")))
        )

        assertTrue(result.success)
        assertEquals(2, attempts)
        assertEquals(2, result.taskResults.getValue("one").attempts)
    }

    @Test
    fun failedDependencySkipsDependentTaskButIndependentTaskContinues() {
        val calls = mutableListOf<String>()
        val master = OrionMasterAgent(
            mapOf("agent" to OrionSpecialistAgent { context ->
                calls += context.task.id
                if (context.task.id == "fail") OrionAgentTaskOutcome(false, "", retryable = false)
                else OrionAgentTaskOutcome(true, "ok")
            })
        )

        val result = master.execute(
            "request",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("fail", "agent", "fail"),
                    OrionAgentTask("dependent", "agent", "depends", setOf("fail")),
                    OrionAgentTask("independent", "agent", "continue")
                )
            )
        )

        assertFalse(result.success)
        assertEquals(OrionAgentTaskState.FAILED, result.taskResults["fail"]?.state)
        assertEquals(OrionAgentTaskState.SKIPPED, result.taskResults["dependent"]?.state)
        assertEquals(OrionAgentTaskState.SUCCESS, result.taskResults["independent"]?.state)
        // These tasks are independent and may execute concurrently; assert membership, not order.
        assertEquals(setOf("fail", "independent"), calls.toSet())
        assertEquals(2, calls.size)
    }

    @Test
    fun independentTasksRunConcurrentlyWithinConfiguredBound() {
        val started = CountDownLatch(2)
        val agent = OrionSpecialistAgent {
            started.countDown()
            val bothStarted = started.await(2, TimeUnit.SECONDS)
            OrionAgentTaskOutcome(bothStarted, if (bothStarted) "parallel" else "")
        }
        val master = OrionMasterAgent(
            mapOf("agent" to agent),
            maxParallelism = 2
        )

        val result = master.execute(
            "run independent tasks",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("one", "agent", "first"),
                    OrionAgentTask("two", "agent", "second")
                )
            )
        )

        assertTrue(result.success)
        assertEquals(2, result.executionOrder.size)
    }

    @Test
    fun everySpecialistReceivesMissionScopedUrgentSeshatRequestPort() {
        val service = OrionSeshatKnowledgeService(
            EmptyOrionKnowledgeRepository,
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int) =
                    listOf(OrionKnowledgeItem("Référence", "Connaissance utile.", "https://example.org/knowledge"))
            },
            OrionKnowledgeDeliveryPort { _, _ -> true },
            onlineSearchAllowed = { true }
        )
        val router = OrionUrgentKnowledgeRequestRouter(service)
        val specialist = OrionSpecialistAgent { context ->
            val acquired = context.requestKnowledgeUrgently(
                query = "Méthode scientifique",
                domain = "physics",
                reason = "Une étape de la mission est bloquée.",
                critical = true
            )
            OrionAgentTaskOutcome(
                success = acquired?.items?.isNotEmpty() == true,
                content = "Mission : ${context.missionId}",
                artifacts = acquired?.items.orEmpty()
            )
        }
        val master = OrionMasterAgent(
            specialists = mapOf("thoth" to specialist),
            urgentKnowledgeRequestRouter = router
        )

        val result = master.execute(
            "Résoudre un problème",
            OrionAgentPlan(listOf(OrionAgentTask("solve", "thoth", "Résoudre")))
        )

        assertTrue(result.success)
        assertTrue(result.missionId?.isNotBlank() == true)
        assertEquals(result.missionId, result.taskResults.getValue("solve").content.removePrefix("Mission : "))
        assertEquals("Référence", result.taskResults.getValue("solve").artifacts.single().title)
    }

    @Test
    fun eachAgentReceivesOnlyItsOwnSeshatInboxKnowledge() {
        val delivered = OrionKnowledgeItem(
            "Référence pour THOTH",
            "Connaissance vérifiée.",
            "orion://inbox/thoth/reference-1"
        )
        val master = OrionMasterAgent(
            specialists = mapOf(
                "thoth" to OrionSpecialistAgent { context ->
                    OrionAgentTaskOutcome(
                        success = context.inboxKnowledge.singleOrNull() == delivered,
                        content = context.inboxKnowledge.singleOrNull()?.title.orEmpty()
                    )
                },
                "sophia" to OrionSpecialistAgent { context ->
                    OrionAgentTaskOutcome(
                        success = context.inboxKnowledge.isEmpty(),
                        content = "Inbox isolée."
                    )
                }
            ),
            knowledgeInboxReader = object : OrionKnowledgeInboxReader {
                override fun read(agentId: String, query: String, limit: Int): List<OrionKnowledgeItem> =
                    if (agentId == "thoth") listOf(delivered) else emptyList()
            }
        )

        val result = master.execute(
            "Mission",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("thoth-task", "thoth", "Résoudre"),
                    OrionAgentTask("sophia-task", "sophia", "Enseigner")
                )
            )
        )

        assertTrue(result.success)
        assertEquals("Référence pour THOTH", result.taskResults.getValue("thoth-task").content)
        assertEquals("Inbox isolée.", result.taskResults.getValue("sophia-task").content)
    }

    @Test
    fun masterAgentInjectsPersistentLearningRepositoryIntoSOPHIAContext() {
        val persisted = mutableListOf<OrionFlashcard>()
        val learningRepository = object : OrionLearningProgressRepository {
            override fun upsertDeck(cards: List<OrionFlashcard>) { persisted += cards }
            override fun saveAssessment(cardId: String, assessment: OrionAnswerAssessment) = Unit
            override fun loadDeck(): List<OrionFlashcard> = persisted.toList()
            override fun loadAssessments(): Map<String, OrionAnswerAssessment> = emptyMap()
        }
        val card = OrionFlashcard("card-1", "Question", "Réponse")
        val master = OrionMasterAgent(
            specialists = mapOf(
                "sophia" to OrionSpecialistAgent { context ->
                    context.learningProgressRepository?.upsertDeck(listOf(card))
                    OrionAgentTaskOutcome(
                        success = context.learningProgressRepository != null,
                        content = "Fiche persistée."
                    )
                }
            ),
            learningProgressRepository = learningRepository
        )

        val result = master.execute(
            "Créer une fiche",
            OrionAgentPlan(listOf(OrionAgentTask("lesson", "sophia", "Créer une fiche")))
        )

        assertTrue(result.success)
        assertEquals(listOf(card), persisted)
    }

    @Test
    fun specialistExecutionIsBoundedByTimeout() {
        val master = OrionMasterAgent(
            mapOf("slow" to OrionSpecialistAgent {
                Thread.sleep(2_000)
                OrionAgentTaskOutcome(true, "too late")
            }),
            maxTaskDurationMillis = 100L
        )

        val result = master.execute(
            "bounded request",
            OrionAgentPlan(listOf(OrionAgentTask("slow-task", "slow", "slow work")))
        )

        assertFalse(result.success)
        assertEquals("agent_execution_timeout", result.taskResults["slow-task"]?.errorCode)
        assertEquals(OrionAgentTaskState.FAILED, result.taskResults["slow-task"]?.state)
    }

    @Test
    fun totalPlanDurationIsBoundedAcrossDependentTasks() {
        val master = OrionMasterAgent(
            mapOf("slow" to OrionSpecialistAgent {
                Thread.sleep(700)
                OrionAgentTaskOutcome(true, "completed")
            }),
            maxTaskDurationMillis = 2_000L,
            maxPlanDurationMillis = 1_000L
        )

        val result = master.execute(
            "bounded plan",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("first", "slow", "first step"),
                    OrionAgentTask("second", "slow", "second step", setOf("first"))
                )
            )
        )

        assertFalse(result.success)
        assertEquals(OrionAgentTaskState.SUCCESS, result.taskResults["first"]?.state)
        // The second task had already started when the mission deadline expired;
        // it is a failed timed-out execution, not an unstarted skipped task.
        assertEquals(OrionAgentTaskState.FAILED, result.taskResults["second"]?.state)
        assertEquals("plan_execution_timeout", result.taskResults["second"]?.errorCode)
    }

    @Test
    fun cyclicPlanIsRejectedBeforeAnyAgentExecutes() {
        var calls = 0
        val master = OrionMasterAgent(
            mapOf("agent" to OrionSpecialistAgent {
                calls++
                OrionAgentTaskOutcome(true, "should not run")
            })
        )

        val result = master.execute(
            "request",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("a", "agent", "A", setOf("b")),
                    OrionAgentTask("b", "agent", "B", setOf("a")),
                    OrionAgentTask("independent", "agent", "independent")
                )
            )
        )

        assertFalse(result.success)
        assertEquals("cyclic_or_unresolvable_dependencies", result.errorCode)
        assertEquals(0, calls)
    }

    @Test
    fun builtInSpecialistsUseConnectedMemorySearchAndModelProviders() {
        var memoryCalls = 0
        var searchCalls = 0
        var modelRequest: OrionModelRequest? = null
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    modelRequest = request
                    return OrionModelResult("Synthèse fondée sur les résultats", "test-model")
                }
            },
            memoryRepository = object : OrionMemoryRepository {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    memoryCalls++
                    return listOf(OrionKnowledgeItem("Mémoire", "Contexte enregistré"))
                }
            },
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    searchCalls++
                    return listOf(OrionKnowledgeItem("Source", "Résultat Web", "https://example.org"))
                }
            },
            onlineSearchAllowed = { true }
        )
        val master = OrionMasterAgent(specialists)
        val result = master.execute(
            "Étudier ORION",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("memory", OrionBuiltInSpecialists.MEMORY, "ORION"),
                    OrionAgentTask("research", OrionBuiltInSpecialists.RESEARCH, "ORION"),
                    OrionAgentTask(
                        "synthesis",
                        OrionBuiltInSpecialists.CONVERSATION,
                        "Synthétiser les résultats",
                        setOf("memory", "research")
                    )
                )
            )
        )

        assertTrue(result.success)
        assertEquals(1, memoryCalls)
        assertEquals(1, searchCalls)
        assertEquals(2, modelRequest?.knowledge?.size)
        assertTrue(result.taskResults.getValue("synthesis").content.contains("Synthèse"))
    }

    @Test
    fun coreDelegatesPlansToItsConfiguredMasterAgent() {
        val master = OrionMasterAgent(
            mapOf("planner-agent" to OrionSpecialistAgent {
                OrionAgentTaskOutcome(true, "coordinated result")
            })
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = master
        )

        val result = core.orchestrate(
            "Run task",
            OrionAgentPlan(listOf(OrionAgentTask("task", "planner-agent", "Execute")))
        )

        assertTrue(result?.success == true)
        assertEquals("coordinated result", result?.taskResults?.get("task")?.content)
    }

    @Test
    fun missionCheckpointsAreEmittedAndPersistenceFailurePreventsAgentExecution() {
        var calls = 0
        val agent = OrionSpecialistAgent {
            calls++
            OrionAgentTaskOutcome(true, "durable result")
        }
        val master = OrionMasterAgent(mapOf("agent" to agent))
        val plan = OrionAgentPlan(listOf(OrionAgentTask("task_one", "agent", "Do work")))
        val snapshots = mutableListOf<OrionMissionCheckpoint>()

        val result = master.execute(
            originalRequest = "Mission objective",
            plan = plan,
            missionId = "mission_durable",
            checkpointListener = { checkpoint ->
                snapshots += checkpoint
                true
            }
        )

        assertTrue(result.success)
        assertEquals(1, calls)
        assertTrue(snapshots.any { it.tasks.single().state == OrionMissionTaskState.RUNNING })
        assertEquals(OrionMissionState.COMPLETED, snapshots.last().state)
        assertEquals("Do work", snapshots.last().tasks.single().instruction)

        calls = 0
        val blocked = master.execute(
            originalRequest = "Mission objective",
            plan = plan,
            missionId = "mission_blocked",
            checkpointListener = { false }
        )
        assertEquals("mission_checkpoint_persistence_failed", blocked.errorCode)
        assertEquals(0, calls)
    }

    @Test
    fun nonRetryableFailureCannotBeReplayedByMissionResume() {
        var calls = 0
        val master = OrionMasterAgent(
            mapOf("agent" to OrionSpecialistAgent {
                calls++
                OrionAgentTaskOutcome(true, "must not run")
            })
        )
        val now = System.currentTimeMillis()
        val plan = OrionAgentPlan(listOf(OrionAgentTask("task", "agent", "Do not replay")))
        val checkpoint = OrionMissionCheckpoint(
            missionId = "mission_non_retryable",
            objective = "Non-retryable mission",
            state = OrionMissionState.FAILED,
            tasks = listOf(
                OrionMissionTaskCheckpoint(
                    taskId = "task",
                    agentId = "agent",
                    state = OrionMissionTaskState.FAILED,
                    attempts = 1,
                    errorCode = "invalid_agent_output",
                    retryable = false,
                    updatedAtEpochMillis = now,
                    instruction = "Do not replay"
                )
            ),
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now
        )

        val rejected = master.execute(
            originalRequest = checkpoint.objective,
            plan = plan,
            missionId = checkpoint.missionId,
            resumeFrom = checkpoint,
            confirmedTaskIds = setOf("task")
        )
        assertEquals("mission_checkpoint_mismatch", rejected.errorCode)
        assertEquals(0, calls)
    }

    @Test
    fun durableMissionsUseOneAttemptPerCheckpointAndResumeWithinRetryBudget() {
        var calls = 0
        val master = OrionMasterAgent(
            mapOf("agent" to OrionSpecialistAgent {
                calls++
                if (calls == 1) OrionAgentTaskOutcome(false, "", retryable = true)
                else OrionAgentTaskOutcome(true, "completed on retry")
            }),
            maxAttempts = 2
        )
        val plan = OrionAgentPlan(listOf(OrionAgentTask("task", "agent", "Execute safely")))
        val snapshots = mutableListOf<OrionMissionCheckpoint>()
        val first = master.execute(
            originalRequest = "Durable retry",
            plan = plan,
            missionId = "mission_durable_retry",
            checkpointListener = { snapshots += it; true }
        )

        assertFalse(first.success)
        assertEquals(1, calls)
        assertEquals(1, first.taskResults.getValue("task").attempts)
        val failedCheckpoint = snapshots.last()
        assertEquals(OrionMissionTaskState.FAILED, failedCheckpoint.tasks.single().state)
        assertTrue("Retry eligibility must survive durable checkpointing", failedCheckpoint.tasks.single().retryable)
        assertEquals(1, failedCheckpoint.tasks.single().attempts)

        val resumed = master.execute(
            originalRequest = failedCheckpoint.objective,
            plan = plan,
            missionId = failedCheckpoint.missionId,
            checkpointListener = { snapshots += it; true },
            resumeFrom = failedCheckpoint,
            confirmedTaskIds = setOf("task")
        )
        assertTrue(resumed.success)
        assertEquals(2, calls)
        assertEquals(2, resumed.taskResults.getValue("task").attempts)
    }

    @Test
    fun checkpointFailureAfterTaskResultPreventsDependentTaskFromStarting() {
        val executed = mutableListOf<String>()
        val master = OrionMasterAgent(
            mapOf("agent" to OrionSpecialistAgent { context ->
                executed += context.task.id
                OrionAgentTaskOutcome(true, "done")
            })
        )
        val plan = OrionAgentPlan(
            listOf(
                OrionAgentTask("first", "agent", "First"),
                OrionAgentTask("second", "agent", "Second", setOf("first"))
            )
        )
        var writes = 0
        val result = master.execute(
            originalRequest = "Checkpoint failure test",
            plan = plan,
            missionId = "mission_checkpoint_failure",
            checkpointListener = {
                writes++
                writes < 3
            }
        )
        assertEquals("mission_checkpoint_persistence_failed", result.errorCode)
        assertEquals(listOf("first"), executed)
    }

    @Test
    fun resumeSkipsSuccessfulTasksAndRequiresConfirmationForInterruptedTasks() {
        val calls = mutableListOf<String>()
        val master = OrionMasterAgent(
            mapOf("agent" to OrionSpecialistAgent { context ->
                calls += context.task.id
                OrionAgentTaskOutcome(true, "result-${context.task.id}")
            })
        )
        val plan = OrionAgentPlan(
            listOf(
                OrionAgentTask("first", "agent", "First task"),
                OrionAgentTask("second", "agent", "Second task", setOf("first"))
            )
        )
        val now = System.currentTimeMillis()
        val checkpoint = OrionMissionCheckpoint(
            missionId = "mission_resume",
            objective = "Resume objective",
            state = OrionMissionState.PAUSED,
            tasks = listOf(
                OrionMissionTaskCheckpoint(
                    taskId = "first",
                    agentId = "agent",
                    state = OrionMissionTaskState.SUCCESS,
                    attempts = 1,
                    result = "result-first",
                    updatedAtEpochMillis = now,
                    instruction = "First task"
                ),
                OrionMissionTaskCheckpoint(
                    taskId = "second",
                    agentId = "agent",
                    state = OrionMissionTaskState.RUNNING,
                    attempts = 1,
                    updatedAtEpochMillis = now,
                    instruction = "Second task",
                    dependsOn = setOf("first")
                )
            ),
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now
        )

        val safeResume = master.execute(
            originalRequest = checkpoint.objective,
            plan = plan,
            missionId = checkpoint.missionId,
            resumeFrom = checkpoint
        )
        assertFalse(safeResume.success)
        assertEquals("confirmation_required", safeResume.taskResults["second"]?.errorCode)
        assertTrue(calls.isEmpty())

        val confirmedResume = master.execute(
            originalRequest = checkpoint.objective,
            plan = plan,
            missionId = checkpoint.missionId,
            resumeFrom = checkpoint,
            confirmedTaskIds = setOf("second")
        )
        assertTrue(confirmedResume.success)
        assertEquals(listOf("second"), calls)
        assertEquals(2, confirmedResume.taskResults["second"]?.attempts)
        assertEquals("result-first", confirmedResume.taskResults["first"]?.content)

        val completedCheckpoint = checkpoint.copy(state = OrionMissionState.COMPLETED)
        val rejectedCompletedResume = master.execute(
            originalRequest = checkpoint.objective,
            plan = plan,
            missionId = checkpoint.missionId,
            resumeFrom = completedCheckpoint,
            confirmedTaskIds = setOf("second")
        )
        assertEquals("mission_checkpoint_state_not_resumable", rejectedCompletedResume.errorCode)
    }


    @Test
    fun cancellationBetweenTasksPersistsCancelledCheckpointAndSkipsRemainingWork() {
        val calls = mutableListOf<String>()
        val token = OrionMissionCancellationToken()
        val snapshots = mutableListOf<OrionMissionCheckpoint>()
        val master = OrionMasterAgent(
            specialists = mapOf("worker" to OrionSpecialistAgent { context ->
                calls += context.task.id
                if (context.task.id == "first") token.cancel()
                OrionAgentTaskOutcome(true, "completed")
            })
        )
        val result = master.execute(
            originalRequest = "Cancel between tasks",
            plan = OrionAgentPlan(listOf(
                OrionAgentTask("first", "worker", "First"),
                OrionAgentTask("second", "worker", "Second", setOf("first"))
            )),
            missionId = "mission_cancel_boundary",
            checkpointListener = { snapshots += it; true },
            cancellationToken = token
        )
        assertFalse(result.success)
        assertEquals("mission_cancelled", result.errorCode)
        assertEquals(OrionMissionState.CANCELLED, snapshots.last().state)
        assertEquals(listOf("first"), calls)
        assertEquals(OrionMissionTaskState.SKIPPED, snapshots.last().tasks.last().state)
    }

    @Test
    fun cancellationInterruptsActiveSpecialistAndRequiresConfirmationForUnknownOutcome() {
        val started = CountDownLatch(1)
        val token = OrionMissionCancellationToken()
        val snapshots = mutableListOf<OrionMissionCheckpoint>()
        val master = OrionMasterAgent(
            mapOf("worker" to OrionSpecialistAgent { context ->
                started.countDown()
                try {
                    while (!context.cancellationToken.isCancellationRequested) {
                        Thread.sleep(10)
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
                OrionAgentTaskOutcome(true, "late result must not be accepted")
            })
        )
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val future = executor.submit<OrionMasterAgentResult> {
                master.execute(
                    originalRequest = "Cancel active task",
                    plan = OrionAgentPlan(listOf(OrionAgentTask("active", "worker", "Long operation"))),
                    missionId = "mission_cancel_active",
                    checkpointListener = { snapshots += it; true },
                    cancellationToken = token
                )
            }
            assertTrue(started.await(2, TimeUnit.SECONDS))
            token.cancel()
            val result = future.get(3, TimeUnit.SECONDS)

            assertFalse(result.success)
            assertEquals("mission_cancelled", result.errorCode)
            assertEquals(OrionAgentTaskState.FAILED, result.taskResults.getValue("active").state)
            assertEquals("mission_cancelled_outcome_unknown", result.taskResults.getValue("active").errorCode)
            assertEquals(OrionMissionState.CANCELLED, snapshots.last().state)
            assertEquals(OrionMissionTaskState.NEEDS_CONFIRMATION, snapshots.last().tasks.single().state)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun unknownSpecialistAndDuplicateIdsAreRejected() {
        val master = OrionMasterAgent(mapOf("known" to OrionSpecialistAgent {
            OrionAgentTaskOutcome(true, "ok")
        }))
        val unknown = master.execute(
            "request",
            OrionAgentPlan(listOf(OrionAgentTask("a", "missing", "A")))
        )
        val duplicate = master.execute(
            "request",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("same", "known", "A"),
                    OrionAgentTask("same", "known", "B")
                )
            )
        )

        assertEquals("invalid_task_definition", unknown.errorCode)
        assertEquals("duplicate_task_id", duplicate.errorCode)
    }
}
