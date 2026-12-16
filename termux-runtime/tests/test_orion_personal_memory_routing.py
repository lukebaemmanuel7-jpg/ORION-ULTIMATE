import tempfile
import unittest

from orion_termux_runtime import OrionTermuxRuntime


class ModelMustNotRun:
    def health(self):
        return True

    def generate(self, _prompt):
        raise AssertionError("Memory intents must be handled by the CORE, not Qwen.")


class PersonalMemoryRoutingTests(unittest.TestCase):
    def make_runtime(self, root, *, enabled):
        return OrionTermuxRuntime(
            root,
            model=ModelMustNotRun(),
            search_provider=type("Provider", (), {"search": lambda *_: []})(),
            personal_memory_enabled=enabled,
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


if __name__ == "__main__":
    unittest.main()
