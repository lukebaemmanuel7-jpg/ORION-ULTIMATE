import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_memory_service import OrionMemoryService


class OrionMemoryServiceTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)

    def tearDown(self):
        self.temp.cleanup()

    def test_personal_memory_requires_explicit_request_and_enabled_setting(self):
        disabled = OrionMemoryService(self.root, personal_memory_enabled=False)
        self.assertFalse(disabled.remember_explicit_personal("Fact", explicitly_requested=True))
        enabled = OrionMemoryService(self.root, personal_memory_enabled=True)
        self.assertFalse(enabled.remember_explicit_personal("Fact", explicitly_requested=False))
        self.assertTrue(enabled.remember_explicit_personal("Fact", explicitly_requested=True))
        self.assertEqual(1, enabled.count("PERSONAL"))

    def test_conversation_turn_is_saved_in_conversation_domain(self):
        service = OrionMemoryService(self.root)
        self.assertTrue(service.save_conversation_turn("user", "Explique la photosynthèse", now_epoch_ms=10))
        self.assertTrue(service.save_conversation_turn("assistant", "La photosynthèse utilise la lumière", now_epoch_ms=11))
        self.assertEqual(2, service.count("CONVERSATION"))

    def test_context_search_is_ranked_and_personal_is_excluded_by_default(self):
        service = OrionMemoryService(self.root, personal_memory_enabled=True)
        service.remember_explicit_personal("Mon sujet privé", explicitly_requested=True)
        service.repository.upsert(__import__("orion_memory").make_record(
            "KNOWLEDGE", "science", "Photosynthèse", "La photosynthèse convertit la lumière",
            tags=("biologie",), now_epoch_ms=20
        ))
        results = service.search_context("photosynthèse lumière")
        self.assertEqual(["KNOWLEDGE"], [record.domain for record in results])
        private = service.search_context("sujet privé", include_personal=True)
        self.assertEqual(["PERSONAL"], [record.domain for record in private])


if __name__ == "__main__":
    unittest.main()
