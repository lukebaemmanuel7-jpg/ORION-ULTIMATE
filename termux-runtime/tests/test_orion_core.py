import threading
import time
import unittest

from orion_core import HeavyTaskCoordinator, OrionCore, SerializedModel


class FakeModel:
    def __init__(self):
        self.entered = threading.Event()
        self.release = threading.Event()
        self.calls = []
        self.active = 0
        self.max_active = 0
        self.fail = False
        self._lock = threading.Lock()

    def generate(self, prompt):
        with self._lock:
            self.active += 1
            self.max_active = max(self.max_active, self.active)
            self.calls.append(prompt)
        self.entered.set()
        try:
            if self.release.is_set() is False:
                self.release.wait(timeout=2)
            if self.fail:
                raise RuntimeError("generation failed")
            return "answer:" + prompt
        finally:
            with self._lock:
                self.active -= 1

    def health(self):
        return True

    def status(self):
        return {"healthy": True, "active_model": "fake"}


class HeavyTaskCoordinatorTests(unittest.TestCase):
    def test_execute_returns_operation_result_and_counts_completion(self):
        coordinator = HeavyTaskCoordinator()

        result = coordinator.execute("index.documents", lambda left, right: left + right, 2, 3)

        self.assertEqual(5, result)
        self.assertEqual(
            {
                "execution": "single-heavy-task",
                "active": False,
                "active_task": None,
                "waiting": 0,
                "completed": 1,
                "failed": 0,
            },
            coordinator.status(),
        )

    def test_failure_is_counted_and_lock_is_released(self):
        coordinator = HeavyTaskCoordinator()

        with self.assertRaisesRegex(ValueError, "bad task"):
            coordinator.execute("failing.task", lambda: (_ for _ in ()).throw(ValueError("bad task")))

        self.assertEqual(1, coordinator.status()["failed"])
        self.assertEqual("recovered", coordinator.execute("recovery.task", lambda: "recovered"))
        self.assertEqual(1, coordinator.status()["completed"])
        self.assertFalse(coordinator.status()["active"])

    def test_reentrant_execution_restores_outer_task_state(self):
        coordinator = HeavyTaskCoordinator()

        def outer():
            self.assertEqual("outer.task", coordinator.status()["active_task"])
            coordinator.execute("inner.task", lambda: None)
            self.assertEqual("outer.task", coordinator.status()["active_task"])

        coordinator.execute("outer.task", outer)

        self.assertEqual(2, coordinator.status()["completed"])
        self.assertIsNone(coordinator.status()["active_task"])

    def test_status_remains_readable_while_heavy_task_is_running(self):
        coordinator = HeavyTaskCoordinator()
        entered = threading.Event()
        release = threading.Event()
        errors = []

        def operation():
            entered.set()
            if not release.wait(timeout=2):
                raise TimeoutError("test release timed out")

        def worker():
            try:
                coordinator.execute("blocked.operation", operation)
            except BaseException as exc:
                errors.append(exc)

        thread = threading.Thread(target=worker)
        thread.start()
        self.assertTrue(entered.wait(timeout=1))
        try:
            snapshot = coordinator.status()
            self.assertTrue(snapshot["active"])
            self.assertEqual("blocked.operation", snapshot["active_task"])
            self.assertEqual(0, snapshot["waiting"])
        finally:
            release.set()
            thread.join(timeout=2)

        self.assertFalse(thread.is_alive())
        self.assertEqual([], errors)
        self.assertFalse(coordinator.status()["active"])


class SerializedModelTests(unittest.TestCase):
    def test_generate_is_serialized_across_threads(self):
        model = FakeModel()
        coordinator = HeavyTaskCoordinator()
        serialized = SerializedModel(model, coordinator)
        first_started = threading.Event()
        second_started = threading.Event()
        results = []
        errors = []

        def call(prompt, started):
            started.set()
            try:
                results.append(serialized.generate(prompt))
            except BaseException as exc:
                errors.append(exc)

        first = threading.Thread(target=call, args=("first", first_started))
        second = threading.Thread(target=call, args=("second", second_started))
        first.start()
        self.assertTrue(first_started.wait(timeout=1))
        self.assertTrue(model.entered.wait(timeout=1))
        second.start()
        self.assertTrue(second_started.wait(timeout=1))

        deadline = time.monotonic() + 1
        while coordinator.status()["waiting"] < 1 and time.monotonic() < deadline:
            time.sleep(0.005)

        try:
            self.assertEqual(1, coordinator.status()["waiting"])
            self.assertEqual(1, model.active)
            self.assertEqual(1, model.max_active)
        finally:
            model.release.set()
            first.join(timeout=2)
            second.join(timeout=2)

        self.assertFalse(first.is_alive())
        self.assertFalse(second.is_alive())
        self.assertEqual([], errors)
        self.assertCountEqual(["answer:first", "answer:second"], results)
        self.assertEqual(1, model.max_active)
        self.assertEqual(2, coordinator.status()["completed"])

    def test_model_errors_propagate_and_next_generation_can_run(self):
        model = FakeModel()
        coordinator = HeavyTaskCoordinator()
        serialized = SerializedModel(model, coordinator)
        model.fail = True
        model.release.set()

        with self.assertRaisesRegex(RuntimeError, "generation failed"):
            serialized.generate("broken")

        model.fail = False
        self.assertEqual("answer:recovered", serialized.generate("recovered"))
        self.assertEqual(1, coordinator.status()["failed"])
        self.assertEqual(1, coordinator.status()["completed"])

    def test_health_and_status_are_delegated_without_generation_lock(self):
        model = FakeModel()
        serialized = SerializedModel(model, HeavyTaskCoordinator())

        self.assertTrue(serialized.health())
        self.assertEqual({"healthy": True, "active_model": "fake"}, serialized.status())
        self.assertEqual([], model.calls)


class OrionCoreTests(unittest.TestCase):
    def test_core_uses_one_coordinator_for_model_and_heavy_operations(self):
        model = FakeModel()
        model.release.set()
        core = OrionCore(model)

        self.assertIsInstance(core.model, SerializedModel)
        self.assertEqual("answer:hello", core.model.generate("hello"))
        self.assertEqual("indexed", core.run_heavy("knowledge.index", lambda: "indexed"))
        self.assertEqual(2, core.coordinator.status()["completed"])
        self.assertEqual("ORION CORE", core.status()["identity"])

    def test_heavy_operation_can_call_model_without_deadlock(self):
        model = FakeModel()
        model.release.set()
        core = OrionCore(model)

        result = core.run_heavy("core.pipeline", core.model.generate, "nested")

        self.assertEqual("answer:nested", result)
        self.assertEqual(1, core.coordinator.status()["completed"])


class OrionCoreFacetRoutingTests(unittest.TestCase):
    def test_canonical_facets_are_declared_in_core(self):
        from orion_core import FACETS
        self.assertEqual(("athena", "seshat", "harmonia", "thoth"), tuple(FACETS))
        self.assertEqual((), FACETS["thoth"].legacy_teams)
        self.assertEqual("deterministic-services-first", FACETS["thoth"].execution)

    def test_routes_science_to_thoth_without_model_generation(self):
        model = FakeModel()
        model.release.set()
        core = OrionCore(model)
        self.assertEqual("thoth", core.route_facet("Résoudre une équation de physique."))
        self.assertEqual([], model.calls)

    def test_routes_knowledge_and_communication_to_their_facets(self):
        self.assertEqual("seshat", OrionCore.route_facet("Indexer une bibliothèque de documents."))
        self.assertEqual("harmonia", OrionCore.route_facet("Traduire ce message en anglais."))

    def test_multidomain_plan_is_minimal_ordered_and_bounded(self):
        core = OrionCore(FakeModel())
        plan = core.plan_facets("Analyser l'architecture et documenter la mémoire.")
        self.assertEqual(("athena", "seshat"), tuple(item.id for item in plan))
        self.assertLessEqual(len(plan), 3)

    def test_empty_or_unclassified_request_uses_athena_fallback(self):
        self.assertEqual(("athena",), OrionCore.route_facets(""))
        self.assertEqual(("athena",), OrionCore.route_facets("Bonjour ORION."))

    def test_facet_limit_is_validated(self):
        with self.assertRaises(ValueError):
            OrionCore.route_facets("architecture", max_facets=0)
        with self.assertRaises(ValueError):
            OrionCore.route_facets("", max_facets=0)


class OrionCoreSpecialistDispatchTests(unittest.TestCase):
    class Executor:
        def __init__(self):
            self.calls = []
        def run_mission(self, task, team_ids=None):
            self.calls.append((task, list(team_ids or [])))
            return {"status": "COMPLETED", "qa_verdict": "PASS", "teams": list(team_ids or [])}

    def test_core_selects_and_dispatches_one_existing_specialist_team(self):
        core = OrionCore(FakeModel())
        executor = self.Executor()
        report = core.run_specialist_mission("Analyser l'architecture du CORE.", executor)
        self.assertEqual([("Analyser l'architecture du CORE.", ["core-01"])], executor.calls)
        self.assertEqual(["athena"], report["facets"])
        self.assertEqual(["core-01"], report["teams"])
        self.assertEqual("orion-core", report["orchestration_owner"])
        self.assertEqual("legacy-specialist-executor", report["execution_owner"])
        self.assertEqual("core-selected-team-plan-sequential-execution-independent-qa", report["collaboration_mode"])

    def test_thoth_is_not_sent_to_a_language_agent_without_a_deterministic_service(self):
        core = OrionCore(FakeModel())
        executor = self.Executor()
        report = core.run_specialist_mission("Calculer une équation de physique.", executor)
        self.assertEqual("DETERMINISTIC_SERVICE_REQUIRED", report["status"])
        self.assertEqual(["thoth"], report["facets"])
        self.assertEqual([], executor.calls)

    def test_mixed_mission_is_blocked_if_thoth_service_is_not_connected(self):
        core = OrionCore(FakeModel())
        executor = self.Executor()
        report = core.run_specialist_mission(
            "Analyser l'architecture et résoudre une équation de physique.",
            executor,
        )
        self.assertEqual("DETERMINISTIC_SERVICE_REQUIRED", report["status"])
        self.assertIn("thoth", report["unresolved_facets"])
        self.assertEqual([], executor.calls)

    def test_explicit_compatibility_team_list_is_validated_by_core(self):
        core = OrionCore(FakeModel())
        executor = self.Executor()
        core.run_specialist_mission("Mission explicite.", executor, team_ids=["mind-01", "connect-01"])
        self.assertEqual(["mind-01", "connect-01"], executor.calls[0][1])
        with self.assertRaises(ValueError):
            core.run_specialist_mission("Mission invalide.", executor, team_ids=["unknown-team"])
        with self.assertRaises(ValueError):
            core.run_specialist_mission("Mission invalide.", executor, team_ids="core-01")
        with self.assertRaises(ValueError):
            core.run_specialist_mission("Mission invalide.", executor, team_ids=["core-01", 7])

    def test_core_refuses_invalid_specialist_executor(self):
        with self.assertRaises(TypeError):
            OrionCore(FakeModel()).run_specialist_mission("Mission.", object())


if __name__ == "__main__":
    unittest.main()
