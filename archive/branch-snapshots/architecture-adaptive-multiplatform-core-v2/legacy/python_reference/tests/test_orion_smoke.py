import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

class OrionSmokeTests(unittest.TestCase):
    def setUp(self):
        sys.path.insert(0, str(ROOT))

    def test_core_imports(self):
        import brain  # noqa: F401
        from modules.memory_core.moteur import statistiques
        self.assertIn("souvenirs", statistiques())

    def test_local_ai_connector_configuration(self):
        from modules.ia_locale import OLLAMA_MODEL, OLLAMA_URL
        self.assertTrue(OLLAMA_MODEL)
        self.assertTrue(OLLAMA_URL.startswith("http://127.0.0.1:"))

    def test_existing_knowledge_search(self):
        from modules.knowledge import statistiques
        self.assertIn("connaissances", statistiques())

if __name__ == "__main__":
    unittest.main()
