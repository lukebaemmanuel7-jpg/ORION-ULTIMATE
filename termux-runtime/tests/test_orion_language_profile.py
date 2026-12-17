import unittest

from orion_language_profile import FrenchCommunicationProfile


class FrenchCommunicationProfileTests(unittest.TestCase):
    def test_french_is_primary_and_requires_correct_natural_expression(self):
        guidance = FrenchCommunicationProfile().system_guidance().casefold()
        self.assertIn("français", guidance)
        self.assertIn("grammaire", guidance)
        self.assertIn("syntaxe", guidance)
        self.assertIn("naturel", guidance)

    def test_adapts_to_user_language_without_copying_mistakes(self):
        guidance = FrenchCommunicationProfile().system_guidance().casefold()
        self.assertIn("expressions familières", guidance)
        self.assertIn("contexte", guidance)
        self.assertIn("ne reproduis pas", guidance)
        self.assertIn("correction", guidance)

    def test_request_hint_is_bounded_and_task_sensitive(self):
        profile = FrenchCommunicationProfile()
        self.assertIn("directement", profile.for_request("Pourquoi ?"))
        self.assertIn("plusieurs éléments", profile.for_request("x" * 800))


if __name__ == "__main__":
    unittest.main()
