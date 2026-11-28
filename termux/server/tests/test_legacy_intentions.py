import unittest

from modules.legacy_intentions import comprendre


class LegacyIntentionsTests(unittest.TestCase):
    def test_greeting(self):
        self.assertEqual(comprendre("Bonjour ORION")["intention"], "salutation")

    def test_greeting_does_not_swallow_question(self):
        self.assertEqual(comprendre("Bonjour ORION, explique-moi Internet")["intention"], "inconnu")

    def test_identity(self):
        self.assertEqual(comprendre("Présente-toi")["intention"], "identite")

    def test_time(self):
        self.assertEqual(comprendre("Quelle heure est-il ?")["intention"], "heure")

    def test_legacy_memory_intent(self):
        self.assertEqual(comprendre("Que sais-tu de moi ?")["intention"], "memoire")

    def test_explicit_memory_prefix(self):
        result = comprendre("Mémorise que ORION doit rester hors ligne")
        self.assertEqual(result["intention"], "retenir")
        self.assertIn("orion doit rester hors ligne", result["parametres"]["contenu"])

    def test_web_search_prefix(self):
        self.assertEqual(comprendre("Recherche sur Internet les nouveautés Android")["intention"], "recherche_web")

    def test_empty(self):
        self.assertEqual(comprendre("")["intention"], "inconnu")


if __name__ == "__main__":
    unittest.main()
