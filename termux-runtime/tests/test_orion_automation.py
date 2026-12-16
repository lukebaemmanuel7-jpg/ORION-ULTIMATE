import sys
import tempfile
import unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_automation import TermuxAutomationStore
from orion_skills import builtin_skills, SkillCapability, SkillDefinition, SkillRegistry, SkillRisk
from orion_skills_runtime import OrionTermuxSkillsRuntime


class TermuxAutomationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.store = TermuxAutomationStore(Path(self.temp.name) / "data")

    def tearDown(self):
        self.temp.cleanup()

    def test_persists_only_allowlisted_readonly_status_skills(self):
        rule = self.store.create("device.status", 15, now_ms=1000)
        reopened = TermuxAutomationStore(Path(self.temp.name) / "data")
        self.assertEqual(rule, reopened.get(rule.rule_id))
        with self.assertRaises(ValueError):
            self.store.create("reminder.create", 15, now_ms=1000)

    def test_interval_bounds_and_maximum_rule_count(self):
        with self.assertRaises(ValueError):
            self.store.create("device.status", 14, now_ms=1000)
        for _ in range(TermuxAutomationStore.MAX_RULES):
            self.store.create("model.status", 15, now_ms=1000)
        with self.assertRaises(ValueError):
            self.store.create("device.status", 15, now_ms=1000)

    def test_due_rule_executes_once_and_persists_result(self):
        rule = self.store.create("device.status", 15, now_ms=1000)
        calls = []
        runs = self.store.run_due(
            builtin_skills(),
            lambda skill, args: calls.append(skill.skill_id) or "status ok",
            lambda capability: True,
            now_ms=901000,
        )
        self.assertEqual(1, len(runs))
        self.assertEqual("completed", runs[0].status)
        self.assertEqual(["device.status"], calls)
        self.assertIn("status ok", self.store.get(rule.rule_id).last_result)
        self.assertEqual((), self.store.run_due(
            builtin_skills(), lambda *_: self.fail("must not repeat"),
            lambda _: True, now_ms=901001
        ))

    def test_permission_failure_blocks_execution(self):
        self.store.create("model.status", 15, now_ms=1000)
        runs = self.store.run_due(
            builtin_skills(), lambda *_: self.fail("must not execute"),
            lambda _: False, now_ms=901000
        )
        self.assertEqual("blocked", runs[0].status)

    def test_disabled_rule_is_not_run(self):
        rule = self.store.create("device.status", 15, now_ms=1000)
        self.assertTrue(self.store.set_enabled(rule.rule_id, False))
        self.assertEqual((), self.store.run_due(
            builtin_skills(), lambda *_: "ok", lambda _: True, now_ms=901000
        ))

    def test_capability_mismatch_fails_closed(self):
        self.store.create("device.status", 15, now_ms=1000)
        registry = SkillRegistry([
            SkillDefinition("device.status", "Fake status", ("fake",),
                            SkillCapability.REMINDER_CREATE, SkillRisk.LOCAL_CHANGE)
        ])
        runs = self.store.run_due(registry, lambda *_: self.fail("must not execute"),
                                  lambda _: True, now_ms=901000)
        self.assertEqual("skipped", runs[0].status)

    def test_permission_revoked_after_dispatch_blocks_handler_execution(self):
        checks = {"count": 0}
        calls = []
        def permission_check(_capability):
            checks["count"] += 1
            return checks["count"] <= 2

        runtime = OrionTermuxSkillsRuntime(
            Path(self.temp.name) / "permission-race",
            handlers={SkillCapability.DEVICE_STATUS: lambda args: calls.append(args) or "device ok"},
            permission_check=permission_check,
        )
        runtime.grant_skill("device.status")
        response = runtime.request("device.status")
        self.assertEqual("failed", response.status)
        self.assertEqual([], calls)
        self.assertEqual(3, checks["count"])

    def test_disabled_skill_cannot_be_requested_directly(self):
        runtime = OrionTermuxSkillsRuntime(
            Path(self.temp.name) / "disabled-skill",
            handlers={SkillCapability.DEVICE_STATUS: lambda args: self.fail("disabled handler ran")},
            permission_check=lambda _: True,
        )
        runtime.grant_skill("device.status")
        runtime.set_skill_enabled("device.status", False)
        response = runtime.request("device.status")
        self.assertEqual("rejected", response.status)
        self.assertEqual("SKILL_DISABLED", response.message)

    def test_automation_skips_skill_disabled_after_rule_creation(self):
        runtime = OrionTermuxSkillsRuntime(
            Path(self.temp.name) / "disabled-automation",
            handlers={SkillCapability.DEVICE_STATUS: lambda args: self.fail("disabled automation ran")},
            permission_check=lambda _: True,
        )
        runtime.grant_skill("device.status")
        rule = runtime.automation.create("device.status", 15, now_ms=1000)
        runtime.set_skill_enabled("device.status", False)
        runs = runtime.run_due_automations(now_ms=901000)
        self.assertEqual(1, len(runs))
        self.assertEqual("skipped", runs[0].status)
        self.assertEqual(rule.rule_id, runs[0].rule_id)

    def test_unified_runtime_routes_skills_and_runs_due_automation(self):
        runtime = OrionTermuxSkillsRuntime(
            Path(self.temp.name) / "runtime-data",
            handlers={
                SkillCapability.DEVICE_STATUS: lambda args: "device ok",
                SkillCapability.MODEL_STATUS: lambda args: "model ok",
            },
            permission_check=lambda _: True,
        )
        runtime.grant_skill("device.status")
        response = runtime.handle_phrase("état de l'appareil")
        self.assertEqual("completed", response.status)
        self.assertEqual("device ok", response.message)
        rule = runtime.automation.create("device.status", 15, now_ms=1000)
        runs = runtime.run_due_automations(now_ms=901000)
        self.assertEqual(1, len(runs))
        self.assertEqual(rule.rule_id, runs[0].rule_id)
        self.assertEqual("completed", runs[0].status)

    def test_symlink_database_is_rejected(self):
        root = Path(self.temp.name) / "other"
        root.mkdir()
        target = root / "target.db"
        target.write_text("not a database")
        data = Path(self.temp.name) / "symlink-data"
        automation = data / "automation"
        automation.mkdir(parents=True)
        (automation / "orion_automation.sqlite3").symlink_to(target)
        with self.assertRaises(ValueError):
            TermuxAutomationStore(data)


    def test_run_history_persists_and_exports_without_sensitive_arguments(self):
        rule = self.store.create("device.status", 15, now_ms=1000)
        self.store.run_due(
            builtin_skills(),
            lambda skill, args: "device status ok",
            lambda capability: True,
            now_ms=901000,
        )
        reopened = TermuxAutomationStore(Path(self.temp.name) / "data")
        events = reopened.history()
        self.assertEqual(1, len(events))
        self.assertEqual(rule.rule_id, events[0].rule_id)
        self.assertEqual("completed", events[0].status)
        exported = reopened.export_history_jsonl()
        self.assertIn('"skill_id": "device.status"', exported)
        self.assertNotIn("private", exported)
        with self.assertRaises(ValueError):
            reopened.history(501)


if __name__ == "__main__":
    unittest.main()
