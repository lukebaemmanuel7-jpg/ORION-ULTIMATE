package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionWatchtowerTest {
    @Test
    fun firstSnapshotCreatesBaselineAndSecondDifferentSnapshotProducesChange() {
        val engine = OrionWatchtowerEngine(InMemoryOrionWatchStore())
        val watch = engine.addWatch(
            "https://example.org/scholarships",
            "Bourses d'études",
            intervalMillis = 60 * 60 * 1_000L,
            nowMillis = 1_000L
        )

        val baseline = engine.recordSnapshot(
            watch.id,
            OrionWatchSnapshot(watch.url, "Bourses", "Date limite : 30 juin."),
            nowMillis = 2_000L
        )
        val changed = engine.recordSnapshot(
            watch.id,
            OrionWatchSnapshot(watch.url, "Bourses", "Date limite : 15 juillet."),
            nowMillis = 3_000L
        )

        assertEquals(OrionWatchCheckState.BASELINE_RECORDED, baseline.state)
        assertEquals(OrionWatchCheckState.CHANGED, changed.state)
    }

    @Test
    fun equivalentContentDoesNotCreateFalseChange() {
        val engine = OrionWatchtowerEngine(InMemoryOrionWatchStore())
        val watch = engine.addWatch("https://example.org/notice", "Avis")
        engine.recordSnapshot(
            watch.id,
            OrionWatchSnapshot(watch.url, "Avis", "Une   annonce importante."),
            nowMillis = 10_000L
        )

        val result = engine.recordSnapshot(
            watch.id,
            OrionWatchSnapshot(watch.url, "Avis", "Une annonce importante."),
            nowMillis = 20_000L
        )

        assertEquals(OrionWatchCheckState.UNCHANGED, result.state)
    }

    @Test
    fun dueWatchesRespectConfiguredIntervalAndRemoval() {
        val engine = OrionWatchtowerEngine(InMemoryOrionWatchStore())
        val watch = engine.addWatch(
            "https://example.org/updates",
            "Actualités",
            intervalMillis = 60 * 60 * 1_000L,
            nowMillis = 1_000L
        )
        engine.recordSnapshot(
            watch.id,
            OrionWatchSnapshot(watch.url, "Actualités", "Première version."),
            nowMillis = 2_000L
        )

        assertTrue(engine.dueWatches(3_000L).isEmpty())
        assertEquals(1, engine.dueWatches(3_602_000L).size)
        assertTrue(engine.removeWatch(watch.id))
        assertFalse(engine.removeWatch(watch.id))
    }

    @Test
    fun watchtowerSpecialistRegistersOnlySearchResultsWithSafeHttpsSources() {
        val store = InMemoryOrionWatchStore()
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.WRITE_MEMORY ||
                    it == OrionCapabilityPermission.READ_MEMORY
            }
        )
        OrionWatchtowerCapabilities.register(registry, OrionWatchtowerEngine(store))
        val specialist = OrionBuiltInSpecialists.create(
            modelGateway = UnavailableOrionModelGateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(
                    OrionKnowledgeItem("Bourse officielle", "Page des bourses.", "https://example.org/scholarships"),
                    OrionKnowledgeItem("Source non sécurisée", "À ignorer.", "http://example.net/news")
                ).take(limit)
            },
            capabilityRegistry = registry,
            onlineSearchAllowed = { true }
        ).getValue(OrionBuiltInSpecialists.WATCHTOWER)

        val outcome = specialist.execute(
            OrionAgentTaskContext(
                originalRequest = "Surveille les bourses.",
                task = OrionAgentTask(
                    id = "register-watches",
                    agentId = OrionBuiltInSpecialists.WATCHTOWER,
                    instruction = "Surveille les bourses."
                ),
                dependencyResults = emptyMap()
            )
        )

        assertTrue(outcome.success)
        assertEquals(1, store.list().size)
        assertEquals("https://example.org/scholarships", store.list().single().url)
    }

    @Test
    fun watchtowerSpecialistDoesNotSearchWhenNetworkPermissionIsDenied() {
        val store = InMemoryOrionWatchStore()
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.WRITE_MEMORY
            }
        )
        OrionWatchtowerCapabilities.register(registry, OrionWatchtowerEngine(store))
        var searches = 0
        val specialist = OrionBuiltInSpecialists.create(
            modelGateway = UnavailableOrionModelGateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    searches++
                    return listOf(OrionKnowledgeItem("Source", "Contenu", "https://example.org"))
                }
            },
            capabilityRegistry = registry,
            onlineSearchAllowed = { false }
        ).getValue(OrionBuiltInSpecialists.WATCHTOWER)

        val outcome = specialist.execute(
            OrionAgentTaskContext(
                originalRequest = "Surveille cette source.",
                task = OrionAgentTask("watch", OrionBuiltInSpecialists.WATCHTOWER, "Recherche des sources."),
                dependencyResults = emptyMap()
            )
        )

        assertFalse(outcome.success)
        assertEquals(0, searches)
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun coreExposesPermissionGatedWatchlistCapabilities() {
        val store = InMemoryOrionWatchStore()
        val engine = OrionWatchtowerEngine(store)
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.WRITE_MEMORY ||
                    it == OrionCapabilityPermission.READ_MEMORY
            }
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            capabilityRegistry = registry,
            watchtowerEngine = engine
        )

        val added = core.executeCapability(
            OrionCapabilityRequest(
                OrionWatchtowerCapabilities.ADD_ID,
                mapOf(
                    "url" to "https://example.org/grants",
                    "topic" to "Bourses"
                )
            )
        )
        val listed = core.executeCapability(
            OrionCapabilityRequest(OrionWatchtowerCapabilities.LIST_ID)
        )
        val removal = core.executeCapability(
            OrionCapabilityRequest(
                OrionWatchtowerCapabilities.REMOVE_ID,
                mapOf("id" to added.data["id"].orEmpty())
            )
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, added.status)
        assertEquals(OrionCapabilityStatus.SUCCESS, listed.status)
        assertEquals("1", listed.data["count"])
        assertEquals(OrionCapabilityStatus.CONFIRMATION_REQUIRED, removal.status)
    }

    @Test
    fun coordinatorEmitsChangeEventsOnlyAfterBaselineAndDueInterval() {
        val engine = OrionWatchtowerEngine(InMemoryOrionWatchStore())
        val watch = engine.addWatch(
            "https://example.org/scholarship",
            "Bourses",
            intervalMillis = 15 * 60 * 1_000L,
            nowMillis = 1_000L
        )
        var content = "Date limite : 30 juin."
        val provider = OrionWatchtowerSnapshotProvider { entry ->
            OrionWatchSnapshot(entry.url, "Bourses", content)
        }
        val coordinator = OrionWatchtowerCheckCoordinator(engine)

        val first = coordinator.checkDue(provider, nowMillis = 2_000L)
        assertTrue(first.changed.isEmpty())
        assertEquals(1, first.checked.size)

        content = "Date limite : 15 juillet."
        val second = coordinator.checkDue(provider, nowMillis = 902_000L)
        assertEquals(1, second.changed.size)
        assertEquals(OrionWatchCheckState.CHANGED, second.changed.single().state)
    }

    @Test
    fun explicitRefreshCanCheckSourcesBeforeTheirPeriodicIntervalExpires() {
        val engine = OrionWatchtowerEngine(InMemoryOrionWatchStore())
        val watch = engine.addWatch(
            "https://example.org/urgent",
            "Avis urgent",
            intervalMillis = 24 * 60 * 60 * 1_000L,
            nowMillis = 1_000L
        )
        engine.recordSnapshot(
            watch.id,
            OrionWatchSnapshot(watch.url, "Avis", "Première version."),
            nowMillis = 2_000L
        )
        val result = OrionWatchtowerCheckCoordinator(engine).checkDue(
            OrionWatchtowerSnapshotProvider { entry ->
                OrionWatchSnapshot(entry.url, "Avis", "Mise à jour urgente.")
            },
            nowMillis = 3_000L,
            force = true
        )

        assertEquals(1, result.changed.size)
        assertEquals(OrionWatchCheckState.CHANGED, result.changed.single().state)
    }

    @Test
    fun coordinatorReportsFetchFailuresWithoutClaimingAChange() {
        val engine = OrionWatchtowerEngine(InMemoryOrionWatchStore())
        val watch = engine.addWatch("https://example.org/notice", "Avis")
        val result = OrionWatchtowerCheckCoordinator(engine).checkDue(
            OrionWatchtowerSnapshotProvider { throw IllegalStateException("source unavailable") },
            nowMillis = 10_000L
        )

        assertTrue(result.checked.isEmpty())
        assertEquals("source unavailable", result.failures[watch.id])
    }

    @Test(expected = IllegalArgumentException::class)
    fun nonHttpsSourceIsRejected() {
        OrionWatchtowerEngine(InMemoryOrionWatchStore())
            .addWatch("http://example.org/updates", "Actualités")
    }

    @Test(expected = IllegalArgumentException::class)
    fun localHostIsRejected() {
        OrionWatchtowerEngine(InMemoryOrionWatchStore())
            .addWatch("https://localhost/admin", "Ne pas surveiller")
    }

    @Test(expected = IllegalArgumentException::class)
    fun internalDnsSuffixIsRejectedBeforeWatchRegistration() {
        OrionWatchtowerEngine(InMemoryOrionWatchStore())
            .addWatch("https://service.internal/status", "Service interne")
    }

    @Test(expected = IllegalArgumentException::class)
    fun trailingDotHostnameIsRejectedBeforeWatchRegistration() {
        OrionWatchtowerEngine(InMemoryOrionWatchStore())
            .addWatch("https://example.org./updates", "Nom d'hôte ambigu")
    }

    @Test(expected = IllegalArgumentException::class)
    fun snapshotFromAnotherSourceIsRejected() {
        val engine = OrionWatchtowerEngine(InMemoryOrionWatchStore())
        val watch = engine.addWatch("https://example.org/updates", "Actualités")
        engine.recordSnapshot(
            watch.id,
            OrionWatchSnapshot("https://attacker.example/updates", "Fausse source", "Contenu")
        )
    }

    @Test
    fun listingWatchEntriesRequiresCoreReadMemoryPermission() {
        val engine = OrionWatchtowerEngine(InMemoryOrionWatchStore())
        engine.addWatch("https://example.org/private-watch", "Veille privée")
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker { false }
        )
        OrionWatchtowerCapabilities.register(registry, engine)

        val list = registry.execute(OrionCapabilityRequest(OrionWatchtowerCapabilities.LIST_ID))
        val due = registry.execute(OrionCapabilityRequest(OrionWatchtowerCapabilities.DUE_ID))

        assertEquals(OrionCapabilityStatus.PERMISSION_DENIED, list.status)
        assertEquals(OrionCapabilityStatus.PERMISSION_DENIED, due.status)
    }

}
