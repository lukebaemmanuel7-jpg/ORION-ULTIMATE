import unittest
from unittest.mock import patch

from api import OrionHandler


class KnowledgeApiTests(unittest.TestCase):
    class FakeHandler:
        def __init__(self, authenticated=True):
            self.response = None
            self.authenticated = authenticated

        def _token_payload(self):
            return {"sub": "test"} if self.authenticated else None

        def _send(self, status, payload):
            self.response = (status, payload)

    def test_save_requires_authentication(self):
        handler = self.FakeHandler(authenticated=False)
        with patch("api.save_knowledge") as save:
            OrionHandler._knowledge_save(handler, {
                "title": "Référence", "content": "Contenu suffisamment long.",
                "source_url": "https://example.org/article",
            })
        self.assertEqual(handler.response[0], 401)
        save.assert_not_called()

    def test_save_uses_separate_knowledge_store(self):
        handler = self.FakeHandler()
        expected = {"status": "success", "id": 7, "updated": False}
        with patch("api.save_knowledge", return_value=expected) as save:
            OrionHandler._knowledge_save(handler, {
                "title": "Référence", "content": "Contenu suffisamment long.",
                "source_url": "https://example.org/article",
            })
        self.assertEqual(handler.response, (200, expected))
        save.assert_called_once_with(
            "Référence", "Contenu suffisamment long.", "https://example.org/article"
        )

    def test_delete_rejects_missing_entry(self):
        handler = self.FakeHandler()
        with patch("api.delete_knowledge", return_value=False):
            OrionHandler._knowledge_delete(handler, {"id": 999})
        self.assertEqual(handler.response[0], 404)


if __name__ == "__main__":
    unittest.main()
