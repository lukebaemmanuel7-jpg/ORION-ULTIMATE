package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionAgentPlanBuilderTest {
    @Test
    fun memoryAndResearchIntentArePlannedAsDependenciesOfSynthesis() {
        val plan = OrionAgentPlanBuilder.build(
            "Recherche sur Internet et rappelle-moi ce que je t'ai déjà dit sur ORION."
        )

        assertEquals(
            listOf("retrieve-memory", "research-web", "synthesize-response"),
            plan.tasks.map { it.id }
        )
        assertEquals(
            setOf("retrieve-memory", "research-web"),
            plan.tasks.last().dependsOn
        )
    }

    @Test
    fun explicitLearningRequestsRouteToPedagogySpecialist() {
        val plan = OrionAgentPlanBuilder.build(
            "Prépare-moi un cours de physique sur la loi d'Ohm avec un exercice corrigé."
        )

        assertEquals(1, plan.tasks.size)
        assertEquals(OrionBuiltInSpecialists.PEDAGOGY, plan.tasks.single().agentId)
    }

    @Test
    fun explicitCalculationRequestsRouteToThoth() {
        val plan = OrionAgentPlanBuilder.build("Calcule (12 + 8) * 3 / 2")

        assertEquals(1, plan.tasks.size)
        assertEquals(OrionBuiltInSpecialists.THOTH, plan.tasks.single().agentId)
    }

    @Test
    fun scienceExercisesRouteToThothButCoursesRemainPedagogical() {
        val exercise = OrionAgentPlanBuilder.build("Résous cet exercice de chimie.")
        val course = OrionAgentPlanBuilder.build("Prépare un cours de physique avec un exercice corrigé.")

        assertEquals(OrionBuiltInSpecialists.THOTH, exercise.tasks.single().agentId)
        assertEquals(OrionBuiltInSpecialists.PEDAGOGY, course.tasks.single().agentId)
    }

    @Test
    fun standaloneMathAndScienceRequestsAreAssignedToThoth() {
        listOf(
            "Aide-moi en mathématiques.",
            "J'ai une question de chimie.",
            "Explique une équation différentielle."
        ).forEach { request ->
            val plan = OrionAgentPlanBuilder.build(request)
            assertEquals(OrionBuiltInSpecialists.THOTH, plan.tasks.single().agentId)
        }
    }

    @Test
    fun coreRunsDeterministicThothSolutionBeforeUsingTheLanguageModel() {
        var modelCalls = 0
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    modelCalls++
                    return OrionModelResult("Réponse du modèle.", "test-model")
                }
            },
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = OrionMasterAgent(specialists)
        )

        val result = core.orchestrateRequest("Calcule 2 + 2")

        assertNotNull(result)
        assertTrue(result!!.success)
        assertEquals(OrionBuiltInSpecialists.THOTH, result.taskResults.values.single().agentId)
        assertTrue(result.taskResults.values.single().content.contains("4"))
        assertEquals(0, modelCalls)
    }

    @Test
    fun explicitMonitoringRequestRoutesToWatchtower() {
        val plan = OrionAgentPlanBuilder.build(
            "Surveille les mises à jour des bourses japonaises et alerte-moi quand une date change."
        )

        assertEquals(2, plan.tasks.size)
        assertEquals(OrionBuiltInSpecialists.WATCHTOWER, plan.tasks.first().agentId)
        assertEquals(setOf("register-watches"), plan.tasks.last().dependsOn)
    }

    @Test
    fun strategyEngineeringCoordinationAndCasualRequestsRouteToTheirPrimaryAgents() {
        assertEquals("athena", OrionAgentPlanBuilder.build("Compare les options et aide-moi à choisir une stratégie.").tasks.single().agentId)
        assertEquals("hephaestus", OrionAgentPlanBuilder.build("Corrige ce code Kotlin et propose les tests.").tasks.single().agentId)
        assertEquals("harmonia", OrionAgentPlanBuilder.build("Coordonne les agents et répartis les tâches.").tasks.single().agentId)
        assertEquals("bes", OrionAgentPlanBuilder.build("Bes, raconte-moi une blague.").tasks.single().agentId)
    }

    @Test
    fun modelBackedSpecialistsReceiveBoundedPriorConversationContext() {
        var capturedConversation: List<OrionConversationTurn> = emptyList()
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult {
                    capturedConversation = request.conversation
                    return OrionModelResult("Décision analysée.", "test-model")
                }
            },
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val priorConversation = listOf(
            OrionConversationTurn(OrionTurnRole.USER, "Nous comparions deux architectures."),
            OrionConversationTurn(OrionTurnRole.ASSISTANT, "La première consomme moins de mémoire.")
        )
        val result = OrionMasterAgent(specialists).execute(
            "Compare les options et aide-moi à choisir une stratégie.",
            OrionAgentPlan(
                listOf(OrionAgentTask("strategy", "athena", "Compare les options."))
            ),
            conversation = priorConversation
        )

        assertTrue(result.success)
        assertEquals(priorConversation, capturedConversation)
    }

    @Test
    fun coreReplyPreservesTheSelectedSpecialistForVocalDelivery() {
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) =
                    OrionModelResult("Comparaison stratégique.", "test-model")
            },
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = OrionMasterAgent(specialists)
        )

        val reply = core.respond("Compare les options et aide-moi à choisir une stratégie.", emptyList())

        assertEquals("athena", reply.speakerAgentId)
        assertEquals("Comparaison stratégique.", reply.text)
    }

    @Test
    fun modelBackedSpecialistReceivesMissionScopedCollaborationMessagesAsKnowledge() {
        val session = OrionAgentCollaborationHub().openMission(setOf("seshat", "athena"))
        val sent = session.contextFor("seshat")!!.send(
            toAgentId = "athena",
            kind = OrionAgentMessageKind.KNOWLEDGE,
            purpose = "verified-reference",
            content = "La source confirme le principe demandé."
        )
        assertTrue(sent.accepted)
        var receivedByModel = false
        val specialist = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult {
                    receivedByModel = request.knowledge.any {
                        it.title.contains("Message KNOWLEDGE de seshat") &&
                            it.content.contains("La source confirme le principe demandé.")
                    }
                    return OrionModelResult("Synthèse collaborative.", "test-model")
                }
            },
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        ).getValue("athena")

        val outcome = specialist.execute(
            OrionAgentTaskContext(
                originalRequest = "Analyse cette référence.",
                task = OrionAgentTask("athena-collaboration", "athena", "Analyse cette référence."),
                dependencyResults = emptyMap(),
                collaboration = session.contextFor("athena")
            )
        )

        assertTrue(outcome.success)
        assertTrue(receivedByModel)
        assertTrue(session.contextFor("athena")!!.receive().isEmpty())
    }

    @Test
    fun modelBackedSpecialistCanRequestUrgentSeshatKnowledgeAndGroundItsSecondAnswer() {
        var modelCalls = 0
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult {
                modelCalls += 1
                return if (modelCalls == 1) {
                    OrionModelResult(
                        "[ORION_KNOWLEDGE_REQUEST] physique | Équations de Maxwell | Une source fiable est nécessaire pour vérifier les hypothèses.",
                        "test-model"
                    )
                } else {
                    assertTrue(request.knowledge.any { it.source == "https://science.example/maxwell" })
                    OrionModelResult("Synthèse vérifiée à partir de la source.", "test-model")
                }
            }
        }
        val evidence = InMemoryOrionKnowledgeGapStore()
        val service = OrionSeshatKnowledgeService(
            repository = EmptyOrionKnowledgeRepository,
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(
                    OrionKnowledgeItem(
                        "Équations de Maxwell",
                        "Présentation des équations de Maxwell et de leurs hypothèses.",
                        "https://science.example/maxwell"
                    )
                )
            },
            deliveryPort = OrionKnowledgeDeliveryPort { _, _ -> true },
            onlineSearchAllowed = { true }
        )
        val router = OrionUrgentKnowledgeRequestRouter(service, evidenceRecorder = evidence)
        val specialist = OrionBuiltInSpecialists.create(
            modelGateway = gateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider,
            urgentKnowledgeRequestRouter = router
        ).getValue("athena")

        val outcome = specialist.execute(
            OrionAgentTaskContext(
                originalRequest = "Compare les options à partir de sources fiables.",
                task = OrionAgentTask("athena-research", "athena", "Compare les options."),
                dependencyResults = emptyMap(),
                missionId = "mission-athena-urgent"
            )
        )

        assertTrue(outcome.success)
        assertEquals("Synthèse vérifiée à partir de la source.", outcome.content)
        assertEquals(2, modelCalls)
        assertTrue(evidence.evidenceSince(0L).isEmpty())
    }

    @Test
    fun primarySpecialistAdaptersAreRegisteredAndUseTheirPersonaProfiles() {
        val prompts = mutableMapOf<String, String>()
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    prompts[request.userMessage.substringAfter("Tu es ").substringBefore(", spécialiste ORION.")] =
                        request.userMessage
                    return OrionModelResult("Analyse terminée.", "test-model")
                }
            },
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        listOf("athena", "hephaestus", "harmonia", "bes").forEach { id ->
            val specialist = specialists[id]
            assertNotNull("Adaptateur manquant : $id", specialist)
            val outcome = specialist!!.execute(
                OrionAgentTaskContext(
                    originalRequest = "Test $id",
                    task = OrionAgentTask("test-$id", id, "Analyse cette demande."),
                    dependencyResults = emptyMap()
                )
            )
            assertTrue("L'adaptateur $id n'a pas répondu.", outcome.success)
            assertEquals("Analyse terminée.", outcome.content)
        }
        assertEquals(setOf("ATHENA", "HEPHAESTUS", "HARMONIA", "BES"), prompts.keys)
        assertTrue(prompts.getValue("HEPHAESTUS").contains("ingénieur logiciel senior"))
        assertTrue(prompts.getValue("ATHENA").contains("Analyse les options"))
    }

    @Test
    fun hephaestusCreatesOnlyAnInactiveDeclarativeDiagnosticSkillDraft() {
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.WRITE_MEMORY
            }
        )
        registry.register(OrionCapabilityDescriptor("runtime.profile", "Profil matériel")) { emptyMap() }
        registry.register(OrionCapabilityDescriptor("models.router.health", "Santé du routeur")) { emptyMap() }
        val factory = OrionSkillFactory(InMemoryOrionSkillStore())
        OrionSkillFactoryCapabilities.register(registry, factory)
        val specialist = OrionBuiltInSpecialists.create(
            modelGateway = UnavailableOrionModelGateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider,
            capabilityRegistry = registry,
            skillFactory = factory
        ).getValue("hephaestus")

        val outcome = specialist.execute(
            OrionAgentTaskContext(
                originalRequest = "Créer une compétence de diagnostic local.",
                task = OrionAgentTask(
                    id = "create-diagnostic-skill",
                    agentId = "hephaestus",
                    instruction = "Créer une compétence de diagnostic local."
                ),
                dependencyResults = emptyMap()
            )
        )

        assertTrue(outcome.success)
        assertEquals(1, factory.list().size)
        assertEquals(OrionSkillState.DRAFT, factory.list().single().state)
        assertEquals(
            listOf("runtime.profile", "models.router.health"),
            factory.list().single().steps.map { it.capabilityId }
        )
    }

    @Test
    fun androidBuildAndProjectDevelopmentRequestsRouteToHephaestus() {
        assertEquals("hephaestus", OrionAgentPlanBuilder.build("Prépare la compilation Android avec Gradle.").tasks.single().agentId)
        assertEquals("hephaestus", OrionAgentPlanBuilder.build("Buildozer android debug pour ORION.").tasks.single().agentId)
    }

    @Test
    fun usersCanAddressSpecialistsDirectlyByTheirCanonicalNames() {
        assertEquals("thoth", OrionAgentPlanBuilder.build("THOTH, résous cet exercice.").tasks.single().agentId)
        assertEquals("sophia", OrionAgentPlanBuilder.build("SOPHIA, explique-moi cette notion.").tasks.single().agentId)
        assertEquals("seshat", OrionAgentPlanBuilder.build("SESHAT, recherche des sources fiables.").tasks.single().agentId)
        assertEquals("mnemosyne", OrionAgentPlanBuilder.build("MNEMOSYNE, retrouve cette information.").tasks.single().agentId)
        assertEquals("argus", OrionAgentPlanBuilder.build("ARGUS, examine les risques.").tasks.single().agentId)
        assertEquals("harmonia", OrionAgentPlanBuilder.build("HARMONIA, coordonne cette mission.").tasks.single().agentId)
    }

    @Test
    fun explicitCoordinatorRunsNamedSpecialistsBeforeSynthesizing() {
        val plan = OrionAgentPlanBuilder.build(
            "HARMONIA, coordonne ATHENA et THOTH pour cette mission."
        )

        assertEquals(
            listOf("coordinate-athena", "coordinate-thoth", "synthesize-response"),
            plan.tasks.map { it.id }
        )
        assertEquals(listOf("athena", "thoth", "harmonia"), plan.tasks.map { it.agentId })
        assertEquals(setOf("coordinate-athena", "coordinate-thoth"), plan.tasks.last().dependsOn)
    }

    @Test
    fun neutralPersonaMentionsDoNotOverrideTheActualRequestIntent() {
        val plan = OrionAgentPlanBuilder.build(
            "Je lis une note qui mentionne ATHENA et THOTH. Explique-moi la différence entre un fait et une opinion."
        )

        assertEquals(OrionBuiltInSpecialists.CONVERSATION, plan.tasks.single().agentId)
    }

    @Test
    fun explicitAddressVerbsStillRouteToTheRequestedSpecialist() {
        assertEquals("thoth", OrionAgentPlanBuilder.build("Consulte THOTH pour ce calcul.").tasks.single().agentId)
        assertEquals("athena", OrionAgentPlanBuilder.build("Demande à ATHENA une analyse stratégique.").tasks.single().agentId)
        assertEquals("harmonia", OrionAgentPlanBuilder.build("Adresse-toi à HARMONIA pour coordonner cette mission.").tasks.single().agentId)
    }

    @Test
    fun incidentalPersonaMentionsAreNotExpandedIntoHarmoniaDelegations() {
        val plan = OrionAgentPlanBuilder.build(
            "HARMONIA, coordonne cette mission. Le document mentionne ATHENA et THOTH comme exemples."
        )

        assertEquals(listOf("harmonia"), plan.tasks.map { it.agentId })
    }

    @Test
    fun harmoniaDelegatesOnlyToPersonasNamedAfterTheCoordinationVerb() {
        val plan = OrionAgentPlanBuilder.build(
            "HARMONIA, coordonne ATHENA et THOTH pour cette mission."
        )

        assertEquals(listOf("athena", "thoth", "harmonia"), plan.tasks.map { it.agentId })
    }

    @Test
    fun explicitAddressIsFoundEvenWhenTheSamePersonaWasMentionedEarlier() {
        val plan = OrionAgentPlanBuilder.build(
            "Le document cite THOTH. Consulte THOTH pour vérifier ce calcul."
        )

        assertEquals("thoth", plan.tasks.last().agentId)
    }

    @Test
    fun firstMentionedPersonaWinsWhenTheRequestIsNotAddressedToACoordinator() {
        val plan = OrionAgentPlanBuilder.build(
            "Demande à THOTH puis à ATHENA de vérifier ces calculs."
        )

        assertEquals("thoth", plan.tasks.single().agentId)
    }

    @Test
    fun allCataloguedSecondaryPersonasHaveExecutableAdapters() {
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) =
                    OrionModelResult("Réponse spécialisée.", "test-model")
            },
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val missing = OrionAgentPersonaCatalog.all()
            .filterNot { it.isMaster }
            .map { it.id }
            .filterNot { it in specialists }
        assertTrue("Adaptateurs absents : $missing", missing.isEmpty())
    }

    @Test
    fun secondaryDomainRequestsRouteToTheirCanonicalSpecialists() {
        assertEquals("argus", OrionAgentPlanBuilder.build("Fais un audit de sécurité Android.").tasks.single().agentId)
        assertEquals("hygieia", OrionAgentPlanBuilder.build("Prépare les tests unitaires de ce module.").tasks.single().agentId)
        assertEquals("horus", OrionAgentPlanBuilder.build("Compare les architectures techniques possibles.").tasks.single().agentId)
        assertEquals("apollo", OrionAgentPlanBuilder.build("Aide-moi pour mon orientation universitaire.").tasks.single().agentId)
        assertEquals("hermes", OrionAgentPlanBuilder.build("Organise mes tâches et prépare un compte rendu.").tasks.single().agentId)
        assertEquals("iris", OrionAgentPlanBuilder.build("Reformule ce message pour une réponse professionnelle.").tasks.single().agentId)
        assertEquals("maat", OrionAgentPlanBuilder.build("Vérifie la conformité et les autorisations.").tasks.single().agentId)
        assertEquals("isis", OrionAgentPlanBuilder.build("Propose un concept visuel créatif.").tasks.single().agentId)
        assertEquals("kronos", OrionAgentPlanBuilder.build("Aide-moi à planifier mon calendrier.").tasks.single().agentId)
        assertEquals("demeter", OrionAgentPlanBuilder.build("Analyse mon budget et les ressources.").tasks.single().agentId)
        val budgetPlan = OrionAgentPlanBuilder.build("Aide-moi à établir mon budget et à comparer les ressources disponibles.")
        assertEquals(listOf("demeter"), budgetPlan.tasks.map { it.agentId })
        val researchPlan = OrionAgentPlanBuilder.build("Recherche des sources fiables sur les bourses universitaires.")
        assertEquals(listOf(OrionBuiltInSpecialists.RESEARCH, OrionBuiltInSpecialists.CONVERSATION), researchPlan.tasks.map { it.agentId })
        assertEquals("talos", OrionAgentPlanBuilder.build("Fais un diagnostic de l'infrastructure du téléphone.").tasks.single().agentId)
    }

    @Test
    fun everyCataloguedSecondaryPersonaHasARegisteredExecutableAdapter() {
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = UnavailableOrionModelGateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val expected = OrionAgentPersonaCatalog.all()
            .filterNot { it.isMaster }
            .mapTo(mutableSetOf()) { it.id }

        assertTrue(
            "Adaptateurs absents : ${(expected - specialists.keys).sorted()}",
            specialists.keys.containsAll(expected)
        )
    }

    @Test
    fun hephaestusCanProposeAnInactiveWatchtowerRefreshSkill() {
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.WRITE_MEMORY
            }
        )
        registry.register(OrionCapabilityDescriptor("watch.list", "Lister les veilles")) { emptyMap() }
        registry.register(
            OrionCapabilityDescriptor(
                "automation.refresh_watchlist",
                "Actualiser les veilles",
                requiredPermissions = setOf(OrionCapabilityPermission.NETWORK)
            )
        ) { emptyMap() }
        val factory = OrionSkillFactory(InMemoryOrionSkillStore())
        OrionSkillFactoryCapabilities.register(registry, factory)
        val specialist = OrionBuiltInSpecialists.create(
            modelGateway = UnavailableOrionModelGateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider,
            capabilityRegistry = registry,
            skillFactory = factory
        ).getValue("hephaestus")

        val outcome = specialist.execute(
            OrionAgentTaskContext(
                originalRequest = "Crée une compétence de veille Watchtower.",
                task = OrionAgentTask(
                    id = "create-watch-skill",
                    agentId = "hephaestus",
                    instruction = "Crée une compétence de veille Watchtower."
                ),
                dependencyResults = emptyMap()
            )
        )

        assertTrue(outcome.success)
        val draft = factory.list().single()
        assertEquals("hephaestus_watch_refresh", draft.id)
        assertEquals(OrionSkillState.DRAFT, draft.state)
        assertEquals(
            listOf("watch.list", "automation.refresh_watchlist"),
            draft.steps.map { it.capabilityId }
        )
    }

    @Test
    fun ordinaryConversationDoesNotInventRetrievalTasks() {
        val plan = OrionAgentPlanBuilder.build("Explique-moi la différence entre un fait et une opinion.")
        assertEquals(1, plan.tasks.size)
        assertEquals(OrionBuiltInSpecialists.CONVERSATION, plan.tasks.single().agentId)
        assertTrue(plan.tasks.single().dependsOn.isEmpty())

        val postalCode = OrionAgentPlanBuilder.build("Comment trouver le code postal de Kinshasa ?")
        assertEquals(OrionBuiltInSpecialists.CONVERSATION, postalCode.tasks.single().agentId)
    }

    @Test
    fun coreOrchestratesUsingConnectedMemoryResearchAndModelProviders() {
        val memoryItem = OrionKnowledgeItem("Souvenir", "La mémoire ORION contient une note.", "memory://note")
        val webItem = OrionKnowledgeItem("Documentation", "Documentation publique ORION.", "https://example.org/orion")
        var modelRequest: OrionModelRequest? = null

        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    modelRequest = request
                    return OrionModelResult("Synthèse des deux sources.", "test-provider")
                }
            },
            memoryRepository = object : OrionMemoryRepository {
                override fun search(query: String, limit: Int) = listOf(memoryItem).take(limit)
            },
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(webItem).take(limit)
            },
            onlineSearchAllowed = { true }
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = OrionMasterAgent(specialists)
        )

        val result = core.orchestrateRequest(
            "Recherche sur Internet et rappelle-moi ce que je t'ai déjà dit sur ORION."
        )

        assertNotNull(result)
        assertTrue(result!!.success)
        assertEquals(
            listOf("retrieve-memory", "research-web", "synthesize-response"),
            result.executionOrder
        )
        assertEquals("Synthèse des deux sources.", result.taskResults["synthesize-response"]?.content)
        assertEquals(2, modelRequest?.knowledge?.size)
        assertTrue(modelRequest?.knowledge?.any { it.source == "memory://note" } == true)
        assertTrue(modelRequest?.knowledge?.any { it.source == "https://example.org/orion" } == true)
    }

    @Test
    fun thothRequestsUrgentSeshatResearchWhenSolverAndModelCannotAnswer() {
        val source = OrionKnowledgeItem(
            "Méthode des équations différentielles",
            "Une référence de cours universitaire.",
            "https://science.example/differential-equations"
        )
        val specialist = OrionBuiltInSpecialists.create(
            modelGateway = UnavailableOrionModelGateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(source).take(limit)
            },
            onlineSearchAllowed = { true }
        ).getValue(OrionBuiltInSpecialists.THOTH)

        val outcome = specialist.execute(
            OrionAgentTaskContext(
                originalRequest = "Résous une équation différentielle.",
                task = OrionAgentTask(
                    id = "urgent-physics-lesson",
                    agentId = OrionBuiltInSpecialists.THOTH,
                    instruction = "Explique une méthode d'équation différentielle."
                ),
                dependencyResults = emptyMap()
            )
        )

        assertTrue(outcome.success)
        assertTrue(outcome.content.contains("recherche urgente"))
        assertEquals(source, outcome.artifacts.single())
    }

    @Test
    fun coreWithoutConfiguredMasterAgentDoesNotPretendOrchestrationExists() {
        val core = OrionCore(modelGateway = UnavailableOrionModelGateway)
        assertNull(core.orchestrateRequest("Organise cette demande"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankRequestIsRejectedByPlanner() {
        OrionAgentPlanBuilder.build("   ")
    }
}
