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

    def test_export_returns_authenticated_knowledge_snapshot(self):
        handler = self.FakeHandler()
        expected = [{"title": "Reference", "content": "Some useful knowledge."}]
        with patch("api.export_knowledge", return_value=expected) as export:
            OrionHandler._knowledge_export(handler, {"limit": 50})
        self.assertEqual(handler.response, (200, {"knowledge": expected}))
        export.assert_called_once_with(50)

    def test_import_validates_entire_batch_before_writing(self):
        handler = self.FakeHandler()
        with patch("api.merge_knowledge") as merge:
            OrionHandler._knowledge_import(handler, {"knowledge": [
                {"title": "Valid", "content": "Long enough content."},
                {"title": "", "content": "Invalid title."},
            ]})
        self.assertEqual(handler.response[0], 400)
        merge.assert_not_called()

    def test_import_rejects_invalid_source_before_writing_batch(self):
        handler = self.FakeHandler()
        with patch("api.merge_knowledge") as merge:
            OrionHandler._knowledge_import(handler, {"knowledge": [
                {"title": "Valid", "content": "Valid knowledge content.", "source": "local:manual"},
                {"title": "Invalid source", "content": "Another valid knowledge entry.", "source": "javascript:alert(1)"},
            ]})
        self.assertEqual(handler.response[0], 400)
        merge.assert_not_called()

    def test_import_merges_knowledge_and_counts_duplicates(self):
        handler = self.FakeHandler()
        with patch("api.merge_knowledge", side_effect=[
            {"status": "success", "already_present": False},
            {"status": "success", "already_present": True},
        ]) as merge:
            OrionHandler._knowledge_import(handler, {"knowledge": [
                {"title": "First", "content": "First knowledge entry.", "source": "local:manual"},
                {"title": "Second", "content": "Second knowledge entry.", "source": "local:manual"},
            ]})
        self.assertEqual(handler.response[0], 200)
        self.assertEqual(handler.response[1]["inserted"], 1)
        self.assertEqual(handler.response[1]["duplicates"], 1)
        self.assertEqual(merge.call_count, 2)

    def test_export_requires_authentication(self):
        handler = self.FakeHandler(authenticated=False)
        with patch("api.export_knowledge") as export:
            OrionHandler._knowledge_export(handler, {"limit": 50})
        self.assertEqual(handler.response[0], 401)
        export.assert_not_called()

    def test_delete_rejects_missing_entry(self):
        handler = self.FakeHandler()
        with patch("api.delete_knowledge", return_value=False):
            OrionHandler._knowledge_delete(handler, {"id": 999})
        self.assertEqual(handler.response[0], 404)


if __name__ == "__main__":
    unittest.main()
