import tempfile
import unittest

from orion_termux_runtime import OrionTermuxRuntime
from orion_memory_crypto import OrionMemoryEncryption


class ModelMustNotRun:
    def health(self):
        return True

    def generate(self, _prompt):
        raise AssertionError("Memory intents must be handled by the CORE, not Qwen.")


class PersonalMemoryRoutingTests(unittest.TestCase):
    def make_runtime(self, root, *, enabled, encrypted=True):
        cipher = None
        if encrypted:
            cipher = OrionMemoryEncryption(f"{root}/memory-keyring.json")
            cipher.initialize("test-passphrase-ORION")
        return OrionTermuxRuntime(
            root,
            model=ModelMustNotRun(),
            search_provider=type("Provider", (), {"search": lambda *_: []})(),
            personal_memory_enabled=enabled,
            memory_cipher=cipher,
        )

    def test_explicit_memory_write_is_saved_when_personal_memory_is_enabled(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = self.make_runtime(root, enabled=True)
            try:
                response = runtime.respond("Retiens que je m'appelle Emmanuel")
                self.assertIn("enregistrée", response)
                records = runtime.memory.repository.search(domains={"PERSONAL"}, limit=10)
                self.assertEqual(1, len(records))
                self.assertIn("Emmanuel", records[0].content)
            finally:
                runtime.close()

    def test_personal_memory_refuses_plaintext_storage_without_encryption(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = self.make_runtime(root, enabled=True, encrypted=False)
            try:
                response = runtime.respond("Retiens que je m'appelle Emmanuel")
                self.assertIn("désactivée", response)
                self.assertEqual(0, runtime.memory.count("PERSONAL"))
            finally:
                runtime.close()

    def test_explicit_memory_write_is_not_saved_when_personal_memory_is_disabled(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = self.make_runtime(root, enabled=False)
            try:
                response = runtime.respond("Retiens que je m'appelle Emmanuel")
                self.assertIn("désactivée", response)
                self.assertEqual(0, runtime.memory.count("PERSONAL"))
            finally:
                runtime.close()

    def test_memory_recall_reads_personal_records_without_calling_qwen(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = self.make_runtime(root, enabled=True)
            try:
                self.assertTrue(runtime.memory.remember_explicit_personal(
                    "Je m'appelle Emmanuel", explicitly_requested=True
                ))
                response = runtime.respond("Que sais-tu de moi ?")
                self.assertIn("Emmanuel", response)
            finally:
                runtime.close()

    def test_hyphenated_remember_me_phrase_is_routed_to_core(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = self.make_runtime(root, enabled=True)
            try:
                response = runtime.respond("Retiens-moi que je préfère le français")
                self.assertIn("enregistrée", response)
                records = runtime.memory.repository.search(domains={"PERSONAL"}, limit=10)
                self.assertTrue(any("préfère le français" in item.content for item in records))
            finally:
                runtime.close()

    def test_memory_deletion_request_fails_closed_without_removing_records(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = self.make_runtime(root, enabled=True)
            try:
                self.assertTrue(runtime.memory.remember_explicit_personal(
                    "Je préfère le français", explicitly_requested=True
                ))
                response = runtime.respond("Efface toute ma mémoire personnelle")
                self.assertIn("Aucune donnée n'a été supprimée", response)
                records = runtime.memory.repository.search(domains={"PERSONAL"}, limit=10)
                self.assertEqual(1, len(records))
            finally:
                runtime.close()


if __name__ == "__main__":
    unittest.main()
