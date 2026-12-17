import tempfile
import unittest
from pathlib import Path

from orion_termux_runtime import OrionTermuxRuntime


class NoNetworkProvider:
    provider_id = "must-not-run"
    def search(self, query, limit):
        raise AssertionError("Le calcul simple ne doit pas utiliser Internet.")


class FakeModel:
    def health(self):
        return True
    def generate(self, prompt):
        return "Réponse locale."


class RuntimeKnowledgeIntegrationTests(unittest.TestCase):
    def test_simple_percentage_is_calculated_locally_and_archived(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=NoNetworkProvider())
            try:
                answer = runtime.respond("25% de 200")
                self.assertIn("50", answer)
                self.assertGreater(runtime.memory.count("KNOWLEDGE"), 0)
                self.assertTrue(any(
                    path.is_file() for path in (runtime.knowledge_library.knowledge / "Calculations").iterdir()
                ))
            finally:
                runtime.close()

    def test_explicit_conversation_knowledge_note_is_saved_to_library(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=NoNetworkProvider())
            try:
                self.assertFalse(runtime.save_knowledge_note(
                    "Définition", "Une définition précise.", explicitly_approved=False
                ))
                self.assertTrue(runtime.save_knowledge_note(
                    "Définition", "Une définition précise.", explicitly_approved=True
                ))
                self.assertGreater(runtime.memory.count("KNOWLEDGE"), 0)
                self.assertTrue(any(
                    path.name.startswith("note-")
                    for path in (runtime.knowledge_library.knowledge / "Documents").iterdir()
                ))
            finally:
                runtime.close()

    def test_explicit_document_import_archives_original_and_indexes_chunks(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=NoNetworkProvider())
            try:
                result = runtime.import_document_bytes(
                    "francais.txt",
                    "Le français possède une grammaire, une syntaxe et un vocabulaire riches.".encode("utf-8"),
                )
                self.assertEqual("extracted", getattr(result.status, "value", result.status))
                self.assertTrue(any(
                    path.name.endswith("francais.txt")
                    for path in (runtime.knowledge_library.knowledge / "Documents").iterdir()
                ))
                self.assertGreater(runtime.memory.count("DOCUMENT"), 0)
            finally:
                runtime.close()


if __name__ == "__main__":
    unittest.main()
