"""Tests de détection des demandes explicites de mémorisation."""
import unittest

from api import OrionHandler


class ExplicitMemoryContentTests(unittest.TestCase):
    def test_preserves_french_accents_and_punctuation(self):
        message = "ORION, mémorise que j'habite à Matadi, près du fleuve."
        self.assertEqual(
            OrionHandler._explicit_memory_content(message),
            "j'habite à Matadi, près du fleuve.",
        )

    def test_accepts_unaccented_voice_transcription(self):
        message = "Orion retiens que mon projet s'appelle ORION"
        self.assertEqual(
            OrionHandler._explicit_memory_content(message),
            "mon projet s'appelle ORION",
        )

    def test_accepts_remember_phrase_without_orion_prefix(self):
        self.assertEqual(
            OrionHandler._explicit_memory_content("Garde en mémoire : préférer le français."),
            "préférer le français.",
        )

    def test_does_not_capture_ordinary_question(self):
        self.assertEqual(
            OrionHandler._explicit_memory_content("Que sais-tu de la télécommunication ?"),
            "",
        )


class MemoryApiValidationTests(unittest.TestCase):
    class FakeHandler:
        def __init__(self):
            self.response = None

        def _token_payload(self):
            return {"sub": "test"}

        def _send(self, status, payload):
            self.response = (status, payload)

    def test_rejects_non_text_memory_content_before_storage(self):
        from unittest.mock import patch
        import api

        handler = self.FakeHandler()
        with patch.object(api, "save_memory") as save:
            OrionHandler._memory_save(handler, {"content": ["not", "text"]})
        self.assertEqual(handler.response[0], 400)
        save.assert_not_called()

    def test_rejects_oversized_metadata_before_storage(self):
        from unittest.mock import patch
        import api

        handler = self.FakeHandler()
        with patch.object(api, "save_memory") as save:
            OrionHandler._memory_save(handler, {
                "content": "Souvenir suffisamment long.",
                "title": "T" * 121,
            })
        self.assertEqual(handler.response[0], 400)
        save.assert_not_called()

    def test_accepts_valid_memory_payload(self):
        from unittest.mock import patch
        import api

        handler = self.FakeHandler()
        with patch.object(api, "save_memory", return_value={"status": "success"}) as save:
            OrionHandler._memory_save(handler, {
                "content": "Souvenir suffisamment long.",
                "title": "Projet ORION",
                "category": "projet",
                "source": "conversation",
            })
        self.assertEqual(handler.response[0], 200)
        save.assert_called_once_with(
            "Souvenir suffisamment long.", "Projet ORION", "projet", "conversation"
        )


if __name__ == "__main__":
    unittest.main()
