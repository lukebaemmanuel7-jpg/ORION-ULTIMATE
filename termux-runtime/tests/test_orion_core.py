import json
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
        status = coordinator.status()
        self.assertEqual("single-active-task", status["execution"])
        self.assertFalse(status["active"])
        self.assertIsNone(status["active_task"])
        self.assertEqual(0, status["waiting"])
        self.assertEqual(1, status["completed"])
        self.assertEqual(0, status["failed"])
        self.assertEqual(2, status["queue_capacity"])
        self.assertEqual("priority-two-slot", status["queue_policy"])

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
    def test_model_and_operations_share_one_sequential_gate(self):
        model = FakeModel()
        model.release.set()
        core = OrionCore(model)

        self.assertIsInstance(core.model, SerializedModel)
        self.assertIs(core.coordinator, core.operation_coordinator)
        self.assertEqual("answer:hello", core.model.generate("hello"))
        self.assertEqual("indexed", core.run_heavy("knowledge.index", lambda: "indexed"))
        self.assertEqual(2, core.coordinator.status()["completed"])
        self.assertEqual(2, core.operation_coordinator.status()["completed"])
        self.assertEqual("ORION CORE", core.status()["identity"])

    def test_specialist_mission_holds_shared_gate_and_queues_model_generation(self):
        model = FakeModel()
        model.release.set()
        core = OrionCore(model)
        entered = threading.Event()
        release = threading.Event()
        errors = []
        results = []

        class BlockingExecutor:
            def execute_specialist_step(self, mission_id, team_id, title, prompt, budget):
                if not entered.is_set():
                    entered.set()
                    if not release.wait(timeout=3):
                        raise TimeoutError("handoff release timed out")
                return {"agent_id": team_id, "status": "COMPLETED", "output": "Étape terminée."}

            def execute_qa_step(self, mission_id, title, prompt, budget):
                return {
                    "agent_id": "qa.core", "status": "COMPLETED",
                    "output": "ORION_QA_VERDICT_V1\\n" + json.dumps({"verdict": "PASS", "findings": []}),
                }

        def run_mission():
            try:
                result = core.run_specialist_mission(
                    "Analyser l'architecture et documenter la mémoire.", BlockingExecutor()
                )
                results.append(("mission", result["status"]))
            except BaseException as exc:
                errors.append(exc)

        def run_model():
            try:
                results.append(("model", core.model.generate("after mission")))
            except BaseException as exc:
                errors.append(exc)

        mission_thread = threading.Thread(target=run_mission)
        mission_thread.start()
        self.assertTrue(entered.wait(timeout=1))
        model_thread = threading.Thread(target=run_model)
        model_thread.start()

        deadline = time.monotonic() + 1
        while core.coordinator.status()["waiting"] < 1 and time.monotonic() < deadline:
            time.sleep(0.005)

        try:
            snapshot = core.coordinator.status()
            self.assertEqual("core.specialist.mission", snapshot["active_task"])
            self.assertEqual(1, snapshot["waiting"])
            self.assertEqual([], model.calls)
        finally:
            release.set()
            mission_thread.join(timeout=3)
            model_thread.join(timeout=3)

        self.assertFalse(mission_thread.is_alive())
        self.assertFalse(model_thread.is_alive())
        self.assertEqual([], errors)
        self.assertEqual("COMPLETED", dict(results)["mission"])
        self.assertEqual("answer:after mission", dict(results)["model"])
        self.assertEqual(["after mission"], model.calls)
        self.assertFalse(core.coordinator.status()["active"])

    def test_light_routes_wait_behind_active_model_generation(self):
        model = FakeModel()
        core = OrionCore(model)
        route_entered = threading.Event()
        release_result = threading.Event()
        results = []
        errors = []

        def light_operation():
            route_entered.set()
            return "light-result"

        core.register_route("light.check", light_operation, heavy=False)

        def run_model():
            try:
                results.append(("model", core.model.generate("blocking")))
            except BaseException as exc:
                errors.append(exc)

        def run_route():
            try:
                results.append(("route", core.dispatch("light.check")))
            except BaseException as exc:
                errors.append(exc)

        model_thread = threading.Thread(target=run_model)
        model_thread.start()
        self.assertTrue(model.entered.wait(timeout=1))
        route_thread = threading.Thread(target=run_route)
        route_thread.start()

        deadline = time.monotonic() + 1
        while core.coordinator.status()["waiting"] < 1 and time.monotonic() < deadline:
            time.sleep(0.005)

        try:
            self.assertEqual(1, core.coordinator.status()["waiting"])
            self.assertFalse(route_entered.is_set())
        finally:
            model.release.set()
            model_thread.join(timeout=3)
            route_thread.join(timeout=3)

        self.assertFalse(model_thread.is_alive())
        self.assertFalse(route_thread.is_alive())
        self.assertEqual([], errors)
        self.assertTrue(route_entered.is_set())
        self.assertEqual("light-result", dict(results)["route"])
        self.assertEqual("answer:blocking", dict(results)["model"])

    def test_heavy_operation_can_call_model_without_deadlock(self):
        model = FakeModel()
        model.release.set()
        core = OrionCore(model)

        result = core.run_heavy("core.pipeline", core.model.generate, "nested")

        self.assertEqual("answer:nested", result)
        self.assertEqual(2, core.coordinator.status()["completed"])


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
        def execute_specialist_step(self, mission_id, team_id, title, prompt, budget):
            self.calls.append(("specialist", mission_id, team_id, title, prompt, budget[0]))
            return {"agent_id": team_id, "status": "COMPLETED", "output": "Livrable vérifiable."}
        def execute_qa_step(self, mission_id, title, prompt, budget):
            self.calls.append(("qa", mission_id, title, prompt, budget[0]))
            return {
                "agent_id": "qa.core", "status": "COMPLETED",
                "output": "ORION_QA_VERDICT_V1\n" + json.dumps({"verdict": "PASS", "findings": []}),
            }

    def test_core_owns_ordered_steps_handoffs_and_independent_qa(self):
        core = OrionCore(FakeModel())
        executor = self.Executor()
        report = core.run_specialist_mission(
            "Analyser l'architecture du CORE et documenter la mémoire.",
            executor,
        )
        self.assertEqual(["core-01", "mind-01"], [call[2] for call in executor.calls if call[0] == "specialist"])
        self.assertEqual("qa", executor.calls[-1][0])
        self.assertEqual("orion-core", report["orchestration_owner"])
        self.assertEqual("orion-agent-single-step-executor", report["execution_owner"])
        self.assertEqual("core-owned-sequential-handoffs-independent-qa", report["collaboration_mode"])
        self.assertEqual("PASS", report["qa_verdict"])
        self.assertEqual("COMPLETED", report["status"])
        self.assertEqual(16, report["remaining_model_calls"])

    def test_core_validates_qa_verdict_and_rejects_malformed_pass(self):
        valid = {"status": "COMPLETED", "output": "ORION_QA_VERDICT_V1\n" + json.dumps({"verdict": "PASS", "findings": []})}
        self.assertEqual(("PASS", []), OrionCore._qa_verdict(valid))
        malformed = {"status": "COMPLETED", "output": "ORION_QA_VERDICT_V1\n" + json.dumps({"verdict": "PASS", "findings": ["issue"]})}
        self.assertEqual("INVALID", OrionCore._qa_verdict(malformed)[0])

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
        self.assertEqual(["mind-01", "connect-01"], [c[2] for c in executor.calls if c[0] == "specialist"])
        with self.assertRaises(ValueError):
            core.run_specialist_mission("Mission invalide.", executor, team_ids=["unknown-team"])
        with self.assertRaises(ValueError):
            core.run_specialist_mission("Mission invalide.", executor, team_ids="core-01")
        with self.assertRaises(ValueError):
            core.run_specialist_mission("Mission invalide.", executor, team_ids=["core-01", 7])

    def test_core_refuses_legacy_or_invalid_specialist_executor(self):
        with self.assertRaises(TypeError):
            OrionCore(FakeModel()).run_specialist_mission("Mission.", object())
        class LegacyExecutor:
            def run_mission(self, task, team_ids=None):
                raise AssertionError("L'ancien scheduler ne doit plus être appelé.")
        with self.assertRaises(TypeError):
            OrionCore(FakeModel()).run_specialist_mission("Mission.", LegacyExecutor())


if __name__ == "__main__":
    unittest.main()
