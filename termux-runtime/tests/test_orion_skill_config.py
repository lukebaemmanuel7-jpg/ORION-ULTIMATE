import sys
import tempfile
import json
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_skill_config import SkillConfigurationStore
from orion_skills import builtin_skills


class SkillConfigurationTests(unittest.TestCase):
    def test_skill_enable_triggers_and_explicit_grants_persist(self):
        with tempfile.TemporaryDirectory() as root:
            store = SkillConfigurationStore(root)
            self.assertFalse(store.is_granted("memory.search"))
            store.grant("memory.search")
            store.set_enabled("web.search", False)
            store.set_triggers("memory.search", ["cherche mes souvenirs", "retrouve mes notes"])
            restored = SkillConfigurationStore(root)
            self.assertTrue(restored.is_granted("memory.search"))
            self.assertIsNone(restored.registry().get("web.search"))
            self.assertEqual(2, len(restored.registry().get("memory.search").triggers))
            restored.revoke("memory.search")
            self.assertFalse(restored.is_granted("memory.search"))

    def test_signed_configuration_round_trip_and_tamper_rejection(self):
        with tempfile.TemporaryDirectory() as source, tempfile.TemporaryDirectory() as target:
            origin = SkillConfigurationStore(source)
            origin.grant("memory.search")
            origin.set_enabled("web.search", False)
            origin.set_triggers("memory.search", ["retrouve mes notes"])
            bundle = origin.export_signed("phrase secrète suffisamment longue")
            destination = SkillConfigurationStore(target)
            destination.import_signed(bundle, "phrase secrète suffisamment longue")
            self.assertTrue(destination.is_granted("memory.search"))
            self.assertIsNone(destination.registry().get("web.search"))
            envelope = json.loads(bundle)
            signature = envelope["signature"]
            envelope["signature"] = ("A" if signature[0] != "A" else "B") + signature[1:]
            tampered = json.dumps(envelope)
            with self.assertRaises(ValueError):
                destination.import_signed(tampered, "phrase secrète suffisamment longue")

    def test_signed_configuration_requires_strong_passphrase_and_known_skills(self):
        with tempfile.TemporaryDirectory() as root:
            store = SkillConfigurationStore(root)
            with self.assertRaises(ValueError):
                store.export_signed("court")
            with self.assertRaises(ValueError):
                store.grant("arbitrary.shell")
            with self.assertRaises(ValueError):
                store.set_triggers("memory.search", [" "])

    def test_audit_history_is_bounded_and_does_not_store_argument_values(self):
        with tempfile.TemporaryDirectory() as root:
            store = SkillConfigurationStore(root)
            skill = builtin_skills().get("memory.search")
            store.record(skill, "completed", 12, {"query": "secret private text"})
            events = store.history()
            self.assertEqual(1, len(events))
            self.assertEqual(("query",), events[0].argument_names)
            exported = store.export_history_jsonl()
            self.assertIn('"argument_names": ["query"]', exported)
            self.assertNotIn("secret private text", exported)


if __name__ == "__main__":
    unittest.main()
