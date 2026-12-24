import tempfile, unittest
from pathlib import Path
from services.capabilities import CapabilityRegistry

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
