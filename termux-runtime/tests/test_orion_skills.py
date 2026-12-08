import sys
import unittest
import tempfile
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_skills import (
    SkillArgumentCollector, SkillCapability, SkillDefinition, SkillExecutionGate, SkillRegistry, SkillRisk, builtin_skills
)


class SkillExecutionTests(unittest.TestCase):
    def definition(self, risk=SkillRisk.READ_ONLY):
        return SkillDefinition(
            "device.status", "État appareil", ("état appareil",),
            SkillCapability.DEVICE_STATUS, risk
        )

    def test_mutating_capability_cannot_claim_readonly_risk(self):
        with self.assertRaises(ValueError):
            SkillDefinition("memory.save", "Save memory", ("save memory",),
                            SkillCapability.MEMORY_SAVE_EXPLICIT, SkillRisk.READ_ONLY)

    def test_exact_trigger_and_ambiguity(self):
        registry = SkillRegistry([
            self.definition(),
            SkillDefinition("model.status", "État modèle", ("état appareil",),
                            SkillCapability.MODEL_STATUS, SkillRisk.READ_ONLY)
        ])
        self.assertEqual(2, len(registry.match("État appareil")))
        self.assertEqual(0, len(registry.match("état des appareils")))

    def test_read_only_executes_with_permission(self):
        calls = []
        gate = SkillExecutionGate(SkillRegistry([self.definition()]),
            lambda skill, args: calls.append(skill.skill_id) or "ok",
            lambda capability: True)
        result = gate.request("device.status")
        self.assertEqual("completed", result.status)
        self.assertEqual(["device.status"], calls)

    def test_mutation_requires_confirmation(self):
        calls = []
        skill = self.definition(SkillRisk.LOCAL_CHANGE)
        gate = SkillExecutionGate(SkillRegistry([skill]),
            lambda skill, args: calls.append(skill.skill_id) or "done",
            lambda capability: True)
        pending = gate.request(skill.skill_id)
        self.assertEqual("confirmation_required", pending.status)
        self.assertEqual([], calls)
        self.assertEqual("rejected", gate.confirm("peut-être").status)
        self.assertEqual([], calls)
        self.assertEqual("completed", gate.confirm("je confirme").status)
        self.assertEqual([skill.skill_id], calls)

    def test_permission_is_rechecked_after_confirmation(self):
        granted = [True]
        skill = self.definition(SkillRisk.LOCAL_CHANGE)
        gate = SkillExecutionGate(SkillRegistry([skill]), lambda *_: "done",
                                  lambda _: granted[0])
        gate.request(skill.skill_id)
        granted[0] = False
        self.assertEqual("rejected", gate.confirm("oui").status)

    def test_invalid_arguments_are_rejected(self):
        gate = SkillExecutionGate(SkillRegistry([self.definition()]), lambda *_: "ok",
                                  lambda _: True)
        self.assertEqual("rejected", gate.request("device.status", {"bad key": "x"}).status)
        self.assertEqual("rejected", gate.request("device.status", {"BadKey": "x"}).status)

    def test_builtin_catalogue_includes_termux_reminder_list_extension(self):
        registry = builtin_skills()
        self.assertIsNotNone(registry.get("memory.search"))
        self.assertIsNotNone(registry.get("reminder.create"))
        self.assertEqual(11, len(registry._skills))
        self.assertIsNotNone(registry.get("reminder.list"))

    def test_phrase_dispatch_refuses_ambiguity_and_routes_unique_match(self):
        calls = []
        registry = SkillRegistry([self.definition()])
        gate = SkillExecutionGate(registry, lambda skill, args: calls.append(skill.skill_id) or "ok",
                                  lambda _: True)
        self.assertEqual("completed", gate.dispatch_phrase("État appareil").status)
        self.assertEqual(["device.status"], calls)

        ambiguous = SkillRegistry([
            self.definition(),
            SkillDefinition("model.status", "État modèle", ("état appareil",),
                            SkillCapability.MODEL_STATUS, SkillRisk.READ_ONLY)
        ])
        gate2 = SkillExecutionGate(ambiguous, lambda *_: self.fail("must not execute"),
                                   lambda _: True)
        self.assertEqual("ambiguous", gate2.dispatch_phrase("état appareil").status)

    def test_request_id_is_idempotent(self):
        calls = []
        gate = SkillExecutionGate(SkillRegistry([self.definition()]),
            lambda skill, args: calls.append(skill.skill_id) or "ok",
            lambda _: True)
        self.assertEqual("completed", gate.request("device.status", request_id="stable-request-01").status)
        self.assertEqual("rejected", gate.request("device.status", request_id="stable-request-01").status)
        self.assertEqual(1, len(calls))


    def test_argument_collector_gathers_reminder_fields_and_validates_retry(self):
        collector = SkillArgumentCollector()
        first = collector.begin("reminder.create")
        self.assertEqual("need_input", first.status)
        self.assertEqual("need_input", collector.accept("Réviser les cours").status)
        self.assertEqual("need_input", collector.accept("demain").status)
        ready = collector.accept("60")
        self.assertEqual("ready", ready.status)
        self.assertEqual("Réviser les cours", ready.arguments["title"])
        self.assertEqual("60", ready.arguments["delay_minutes"])
        self.assertFalse(collector.has_pending)

    def test_argument_collector_cancels_and_expires(self):
        now = [10.0]
        collector = SkillArgumentCollector(clock=lambda: now[0])
        collector.begin("web.search")
        self.assertEqual("cancelled", collector.accept("annule").status)
        collector.begin("web.search")
        now[0] += 121.0
        self.assertEqual("expired", collector.accept("télécommunications").status)

    def test_argument_collector_validates_package_names(self):
        collector = SkillArgumentCollector()
        collector.begin("app.open")
        self.assertEqual("need_input", collector.accept("application inconnue").status)
        result = collector.accept("com.example.reader")
        self.assertEqual("ready", result.status)
        self.assertEqual("com.example.reader", result.arguments["package_name"])


    def test_termux_runtime_collects_arguments_before_dispatch(self):
        from orion_skills_runtime import OrionTermuxSkillsRuntime
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxSkillsRuntime(
                root,
                {SkillCapability.MEMORY_SEARCH: lambda args: args["query"]},
                lambda _: True,
            )
            runtime.grant_skill("memory.search")
            first = runtime.request("memory.search", request_id="multi-turn-0001")
            self.assertEqual("need_input", first.status)
            completed = runtime.continue_arguments("projet ORION")
            self.assertEqual("completed", completed.status)
            self.assertEqual("projet ORION", completed.message)
            duplicate = runtime.request("memory.search", {"query": "autre"}, request_id="multi-turn-0001")
            self.assertEqual("rejected", duplicate.status)


    def test_runtime_configuration_reloads_aliases_and_revokes_grants(self):
        from orion_skills_runtime import OrionTermuxSkillsRuntime
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxSkillsRuntime(
                root,
                {SkillCapability.MEMORY_SEARCH: lambda args: args["query"]},
                lambda _: True,
            )
            runtime.grant_skill("memory.search")
            runtime.set_skill_triggers("memory.search", ["retrouve mes notes"])
            self.assertEqual("completed", runtime.handle_phrase("retrouve mes notes", {"query": "cours"}).status)
            runtime.revoke_skill("memory.search")
            self.assertEqual("rejected", runtime.request("memory.search", {"query": "cours"}).status)

    def test_runtime_audit_does_not_store_search_text(self):
        from orion_skills_runtime import OrionTermuxSkillsRuntime
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxSkillsRuntime(
                root,
                {SkillCapability.MEMORY_SEARCH: lambda args: args["query"]},
                lambda _: True,
            )
            runtime.grant_skill("memory.search")
            runtime.request("memory.search", {"query": "phrase confidentielle"})
            history = runtime.export_skill_history()
            self.assertIn('"query"', history)
            self.assertNotIn("phrase confidentielle", history)


    def test_persistent_per_skill_grant_and_revocation_block_confirmation(self):
        from orion_skills_runtime import OrionTermuxSkillsRuntime
        with tempfile.TemporaryDirectory() as root:
            calls = []
            runtime = OrionTermuxSkillsRuntime(
                root,
                {SkillCapability.REMINDER_CREATE: lambda args: calls.append(dict(args)) or "created"},
                lambda _: True,
            )
            denied = runtime.request("reminder.create", {"title": "Test", "delay_minutes": "15"})
            self.assertEqual("rejected", denied.status)
            runtime.grant_skill("reminder.create")
            pending = runtime.request("reminder.create", {"title": "Test", "delay_minutes": "15"})
            self.assertEqual("confirmation_required", pending.status)
            self.assertEqual("rejected", runtime.confirm("peut-être").status)
            runtime.revoke_skill("reminder.create")
            self.assertEqual("rejected", runtime.confirm("je confirme").status)
            self.assertEqual([], calls)

    def test_skill_audit_redacts_argument_values(self):
        from orion_skills_runtime import OrionTermuxSkillsRuntime
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxSkillsRuntime(
                root, {SkillCapability.MEMORY_SEARCH: lambda args: "ok"}, lambda _: True
            )
            runtime.grant_skill("memory.search")
            result = runtime.request("memory.search", {"query": "secret private text"})
            self.assertEqual("completed", result.status)
            history = runtime.export_skill_history()
            self.assertIn("query", history)
            self.assertNotIn("secret private text", history)


    def test_revoking_skill_cancels_pending_argument_collection(self):
        from orion_skills_runtime import OrionTermuxSkillsRuntime
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxSkillsRuntime(
                root,
                {SkillCapability.MEMORY_SEARCH: lambda args: "ok"},
                lambda _: True,
            )
            runtime.grant_skill("memory.search")
            pending = runtime.request("memory.search", request_id="revoke-pending-01")
            self.assertEqual("need_input", pending.status)
            runtime.revoke_skill("memory.search")
            self.assertFalse(runtime.arguments.has_pending)
            self.assertEqual("rejected", runtime.continue_arguments("private query").status)


    def test_ambiguous_confirmation_keeps_pending_request_until_resolved(self):
        from orion_skills_runtime import OrionTermuxSkillsRuntime
        calls = []
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxSkillsRuntime(
                root,
                {SkillCapability.OPEN_APP: lambda args: calls.append(args["package_name"]) or "opened"},
                lambda _: True,
            )
            runtime.grant_skill("app.open")
            pending = runtime.request("app.open", {"package_name": "com.example.reader"}, request_id="open-app-0001")
            self.assertEqual("confirmation_required", pending.status)
            self.assertTrue(runtime.gate.has_pending_confirmation)
            ambiguous = runtime.confirm("peut-être")
            self.assertEqual("rejected", ambiguous.status)
            self.assertTrue(runtime.gate.has_pending_confirmation)
            self.assertEqual([], calls)
            completed = runtime.confirm("je confirme")
            self.assertEqual("completed", completed.status)
            self.assertEqual(["com.example.reader"], calls)



    def test_grant_requires_real_adapter_and_platform_availability(self):
        from orion_skills_runtime import OrionTermuxSkillsRuntime
        with tempfile.TemporaryDirectory() as root:
            no_adapter = OrionTermuxSkillsRuntime(root, {}, lambda _: True)
            with self.assertRaises(PermissionError):
                no_adapter.grant_skill("memory.search")
        with tempfile.TemporaryDirectory() as root:
            denied_platform = OrionTermuxSkillsRuntime(
                root, {SkillCapability.MEMORY_SEARCH: lambda args: "ok"}, lambda _: False
            )
            with self.assertRaises(PermissionError):
                denied_platform.grant_skill("memory.search")

if __name__ == "__main__":
    unittest.main()
