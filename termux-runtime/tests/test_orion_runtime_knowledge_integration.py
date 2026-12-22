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

    def test_knowledge_export_import_rebuilds_offline_document_index(self):
        with tempfile.TemporaryDirectory() as root:
            source_root = Path(root) / "source"
            target_root = Path(root) / "target"
            source_root.mkdir()
            target_root.mkdir()
            source = Path(root) / "cours.txt"
            source.write_text(
                "Les télécommunications transmettent des informations à distance par des signaux.",
                encoding="utf-8",
            )
            source_runtime = OrionTermuxRuntime(
                source_root, model=FakeModel(), search_provider=NoNetworkProvider()
            )
            try:
                imported = source_runtime.archive_knowledge_file(source, category="books")
                self.assertTrue(imported["indexed"])
                bundle = Path(root) / "knowledge-export.zip"
                source_runtime.knowledge_library.export_knowledge(bundle)
            finally:
                source_runtime.close()
            target_runtime = OrionTermuxRuntime(
                target_root, model=FakeModel(), search_provider=NoNetworkProvider()
            )
            try:
                result = target_runtime.import_knowledge_export(bundle)
                self.assertGreaterEqual(result["imported"], 2)
                self.assertGreater(target_runtime.memory.count("DOCUMENT"), 0)
            finally:
                target_runtime.close()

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
                    "-note-" in path.name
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
                self.assertEqual(runtime.memory.count("DOCUMENT"), 0)
                self.assertTrue(result.chunks)
                saved = runtime.save_document_chunks([result.chunks[0].id])
                self.assertGreater(saved, 0)
                self.assertGreater(runtime.memory.count("DOCUMENT"), 0)
            finally:
                runtime.close()


if __name__ == "__main__":
    unittest.main()
