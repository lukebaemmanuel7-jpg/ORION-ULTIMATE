import sys, tempfile, unittest, types
from pathlib import Path
from unittest.mock import patch
from services.capabilities import CapabilityRegistry
from core.orchestrator import OrionServerCore

class FakeModel:
    available = False

    def generate(self, _prompt):
        raise AssertionError("model must not be used for explicit web research")


class PreservedCapabilityIntegrationTests(unittest.TestCase):
    def test_existing_calculator_is_loaded_from_immutable_source_mirror(self):
        root = Path(__file__).resolve().parents[2]
        runtime = root / "source" / "termux-runtime"
        with tempfile.TemporaryDirectory() as data:
            registry = CapabilityRegistry(runtime, Path(data))
            result = registry.calculate("calcule 2 + 2")
            self.assertIsNotNone(result)
            self.assertEqual(result["result"], "4")
            self.assertTrue(result["verified"])
    def test_explicit_web_research_is_routed_through_core_without_network_fixture(self):
        root = Path(__file__).resolve().parents[2]
        runtime = root / "source" / "termux-runtime"

        class Provider:
            provider_id = "offline-test"
            def search(self, query, limit):
                from orion_web_research import SearchHit
                self.query = query
                self.limit = limit
                return [SearchHit(
                    "https://example.org/5g", "5G networks",
                    "Technical information about 5G networks.", self.provider_id
                )]

        with tempfile.TemporaryDirectory() as data:
            provider = Provider()
            registry = CapabilityRegistry(runtime, Path(data), web_research_provider=provider)
            core = OrionServerCore(registry, FakeModel())
            result = core.execute(
                "cherche sur le web : 5G en Afrique",
                context={"memories": [{"title": "secret", "content": "private local context"}]},
            )
        self.assertEqual(result["status"], "COMPLETED")
        self.assertEqual(result["capability"], "web.research")
        self.assertEqual(result["result"]["query"], "5G en Afrique")
        self.assertEqual(result["result"]["results"][0]["canonical_url"], "https://example.org/5g")
        self.assertEqual(provider.limit, 5)
        self.assertNotIn("private local context", provider.query)

    def test_empty_explicit_web_search_does_not_fall_through_to_language_model(self):
        root = Path(__file__).resolve().parents[2]
        runtime = root / "source" / "termux-runtime"
        with tempfile.TemporaryDirectory() as data:
            registry = CapabilityRegistry(runtime, Path(data))
            core = OrionServerCore(registry, FakeModel())
            result = core.execute("cherche sur le web")
        self.assertEqual(result["status"], "CAPABILITY_UNAVAILABLE")
        self.assertEqual(result["capability"], "web.research")
        self.assertIn("Précise le sujet", result["message"])

    def test_capability_manifest_does_not_overstate_unwired_domains(self):
        root = Path(__file__).resolve().parents[2]
        runtime = root / "source" / "termux-runtime"
        with tempfile.TemporaryDirectory() as data:
            registry = CapabilityRegistry(runtime, Path(data))
            manifest = {item["id"]: item for item in registry.describe(model_available=False)}
        self.assertEqual(manifest["calculator.simple"]["status"], "ready")
        self.assertEqual(manifest["web_research"]["status"], "ready")
        self.assertEqual(manifest["memory.private_vault"]["status"], "disabled")
        self.assertEqual(manifest["documents.parse"]["status"], "ready")
        self.assertEqual(manifest["knowledge.kiwix_search"]["status"], "source_found_not_wired")
        self.assertEqual(manifest["federation.revocation"]["status"], "disabled")


    def test_preserved_document_processor_is_exposed_through_capability_registry(self):
        root = Path(__file__).resolve().parents[2]
        runtime = root / "source" / "termux-runtime"
        with tempfile.TemporaryDirectory() as data:
            registry = CapabilityRegistry(runtime, Path(data))
            result = registry.parse_document("notes.txt", "Bonjour, le réseau fonctionne.".encode("utf-8"), "text/plain")
        self.assertEqual(result["status"], "extracted")
        self.assertEqual(result["format"], "txt")
        self.assertEqual(result["execution"], "in_memory_read_only")
        self.assertFalse(result["persisted"])
        self.assertTrue(result["chunks"])
        self.assertEqual(result["text"], "Bonjour, le réseau fonctionne.")

    def test_document_modules_reject_preloaded_untrusted_origins(self):
        root = Path(__file__).resolve().parents[2]
        runtime = root / "source" / "termux-runtime"
        with tempfile.TemporaryDirectory() as data, tempfile.TemporaryDirectory() as untrusted:
            registry = CapabilityRegistry(runtime, Path(data))
            for module_name in ("orion_documents", "orion_termux_document_adapters"):
                fake = types.ModuleType(module_name)
                fake.__file__ = str(Path(untrusted) / (module_name + ".py"))
                with patch.dict(sys.modules, {module_name: fake}):
                    with self.assertRaisesRegex(RuntimeError, "source non approuvée"):
                        registry.parse_document("notes.txt", b"Bonjour", "text/plain")

    def test_trusted_source_runtime_is_pinned_ahead_of_working_directory(self):
        root = Path(__file__).resolve().parents[2]
        runtime = (root / "source" / "termux-runtime").resolve()
        with tempfile.TemporaryDirectory() as shadow:
            shadow_path = Path(shadow)
            (shadow_path / "orion_calculator.py").write_text("raise RuntimeError('shadowed')", encoding="utf-8")
            sys.path.insert(0, shadow)
            try:
                with tempfile.TemporaryDirectory() as data:
                    CapabilityRegistry(runtime, Path(data))
                    self.assertEqual(Path(sys.path[0]).resolve(), runtime)
            finally:
                if shadow in sys.path:
                    sys.path.remove(shadow)

    def test_existing_knowledge_library_status_adapter(self):
        root = Path(__file__).resolve().parents[2]
        runtime = root / "source" / "termux-runtime"
        with tempfile.TemporaryDirectory() as data:
            registry = CapabilityRegistry(runtime, Path(data))
            status = registry.knowledge_status()
            self.assertTrue(status["available"])
            self.assertEqual(status["knowledge_files"], 0)
            self.assertTrue(status["private_separated"])
            self.assertFalse(status["private_plaintext_import"])

if __name__ == "__main__":
    unittest.main()
