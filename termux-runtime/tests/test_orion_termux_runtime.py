import tempfile
import unittest
from pathlib import Path

from orion_termux_runtime import OrionTermuxRuntime, LocalQwenClient


class FakeModel:
    def health(self):
        return True
    def generate(self, prompt):
        self.last_prompt = prompt
        return "Réponse locale de test."


class RuntimeIntegrationTests(unittest.TestCase):
    def test_runtime_initializes_without_daemon_or_microphone(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=type("P", (), {"search": lambda *_: []})())
            status = runtime.status()
            self.assertTrue(status["runtime"] == "ready")
            self.assertFalse(status["voice_microphone_enabled"])
            self.assertFalse(status["background_daemon"])
            runtime.close()

    def test_conversation_routes_through_shared_orchestrator_and_model(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=type("P", (), {"search": lambda *_: []})())
            answer = runtime.respond("Explique la télécommunication.")
            self.assertEqual("Réponse locale de test.", answer)
            self.assertIn("télécommunication", model.last_prompt.lower())
            runtime.close()

    def test_personal_memory_and_conversation_persistence_are_opt_in(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=type("P", (), {"search": lambda *_: []})())
            runtime.respond("Bonjour ORION.")
            self.assertEqual(0, runtime.memory.count("CONVERSATION"))
            self.assertFalse(runtime.memory.remember_explicit_personal(
                "préférence personnelle", explicitly_requested=True))
            runtime.close()

    def test_local_model_rejects_remote_host(self):
        with self.assertRaises(ValueError):
            LocalQwenClient("http://example.com:8080")


    def test_document_import_saves_only_explicitly_selected_chunks(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=type("P", (), {"search": lambda *_: []})())
            document_path = Path(root) / "sample.txt"
            document_path.write_text("La télécommunication transmet des informations à distance. " * 30, encoding="utf-8")
            result = runtime.import_document(document_path)
            self.assertEqual("extracted", result.status.value)
            self.assertGreater(len(result.chunks), 0)
            self.assertEqual(1, runtime.save_document_chunks([result.chunks[0].id]))
            self.assertEqual(1, runtime.memory.count("DOCUMENT"))
            runtime.close()

    def test_pdf_extractor_is_injected_and_bounded(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(
                root, model=model, search_provider=type("P", (), {"search": lambda *_: []})(),
                pdf_extractor=lambda data, maximum: "Texte PDF extrait."
            )
            pdf_path = Path(root) / "sample.pdf"
            pdf_path.write_bytes(b"%PDF-test")
            result = runtime.import_document(pdf_path)
            self.assertEqual("extracted", result.status.value)
            self.assertIn("Texte PDF", result.text)
            runtime.close()


if __name__ == "__main__":
    unittest.main()
