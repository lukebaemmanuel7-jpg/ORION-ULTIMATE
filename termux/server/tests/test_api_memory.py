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


if __name__ == "__main__":
    unittest.main()
