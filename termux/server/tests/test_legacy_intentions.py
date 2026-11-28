import unittest

from modules.legacy_intentions import comprendre


class LegacyIntentionsTests(unittest.TestCase):
    def test_greeting(self):
        self.assertEqual(comprendre("Bonjour ORION")["intention"], "salutation")

    def test_greeting_does_not_swallow_question(self):
        self.assertEqual(
            comprendre("Bonjour ORION, explique-moi Internet"),
            {"intention": "inconnu", "texte_normalise": "bonjour orion explique moi internet", "parametres": {}},
        )

    def test_identity(self):
        self.assertEqual(comprendre("Présente-toi")["intention"], "identite")

    def test_time(self):
        self.assertEqual(comprendre("Quelle heure est-il ?")["intention"], "heure")


if __name__ == "__main__":
    unittest.main()
