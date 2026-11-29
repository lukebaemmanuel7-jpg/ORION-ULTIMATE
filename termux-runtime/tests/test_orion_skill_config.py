import sys
import tempfile
import json
import base64
import hashlib
import hmac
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
            payload = base64.b64decode(json.loads(bundle)["payload"]).decode("utf-8")
            self.assertEqual(
                '{"grants":{"memory.search":true},"skills":{"memory.search":{"enabled":true,"triggers":["retrouve mes notes"]},"web.search":{"enabled":false,"triggers":["recherche sur le web","cherche sur internet"]}},"version":1}',
                payload,
            )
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


    def test_import_rejects_noncanonical_signed_payload(self):
        with tempfile.TemporaryDirectory() as root:
            source = SkillConfigurationStore(Path(root) / "source")
            bundle = json.loads(source.export_signed("phrase secrète suffisamment longue"))
            raw = base64.b64decode(bundle["payload"]).decode("utf-8")
            noncanonical = json.dumps(json.loads(raw), ensure_ascii=False, indent=2).encode("utf-8")
            salt = base64.b64decode(bundle["salt"])
            key = hashlib.pbkdf2_hmac("sha256", "phrase secrète suffisamment longue".encode("utf-8"),
                                      salt, SkillConfigurationStore.PBKDF2_ROUNDS, dklen=32)
            bundle["payload"] = base64.b64encode(noncanonical).decode("ascii")
            bundle["signature"] = base64.b64encode(hmac.new(key, noncanonical, hashlib.sha256).digest()).decode("ascii")
            target = SkillConfigurationStore(Path(root) / "target")
            with self.assertRaises(ValueError):
                target.import_signed(json.dumps(bundle), "phrase secrète suffisamment longue")

    def test_normalized_duplicate_triggers_are_rejected(self):
        with tempfile.TemporaryDirectory() as root:
            store = SkillConfigurationStore(root)
            with self.assertRaises(ValueError):
                store.set_triggers("memory.search", ["Cherche mes notes", "cherche   mes notes"])


if __name__ == "__main__":
    unittest.main()
