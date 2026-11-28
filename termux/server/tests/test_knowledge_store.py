import unittest

from modules.knowledge_store import _normalize, enregistrer


class KnowledgeStoreValidationTests(unittest.TestCase):
    def test_normalize_removes_accents(self):
        self.assertEqual(_normalize("Télécommunication"), "telecommunication")

    def test_rejects_non_http_source(self):
        result = enregistrer("Référence", "Contenu suffisamment long.", "javascript:alert(1)")
        self.assertEqual(result["status"], "error")

    def test_rejects_url_with_credentials(self):
        result = enregistrer("Référence", "Contenu suffisamment long.", "https://user:pass@example.org/article")
        self.assertEqual(result["status"], "error")

    def test_rejects_invalid_port(self):
        result = enregistrer("Référence", "Contenu suffisamment long.", "https://example.org:99999/article")
        self.assertEqual(result["status"], "error")

    def test_rejects_short_content(self):
        result = enregistrer("Référence", "court", "https://example.org/article")
        self.assertEqual(result["status"], "error")


if __name__ == "__main__":
    unittest.main()
