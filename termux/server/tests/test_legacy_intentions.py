import unittest

from modules.legacy_intentions import comprendre
from modules.conversation_context import contextualiser_suivi
from modules.conversation_context import contextualiser_suivi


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

    def test_followup_uses_previous_topic(self):
        result = contextualiser_suivi(
            "Donne des exemples",
            [{"role": "user", "content": "Explique la différence entre Internet et le Web"}],
        )
        self.assertIn("différence entre Internet et le Web", result)
        self.assertIn("exemples", result)

    def test_new_question_is_not_rewritten(self):
        message = "Explique la photosynthèse"
        self.assertEqual(
            contextualiser_suivi(message, [{"role": "user", "content": "Internet ?"}]),
            message,
        )

    def test_empty(self):
        self.assertEqual(comprendre("")["intention"], "inconnu")

    def test_knowledge_commands(self):
        self.assertEqual(comprendre("Affiche mes connaissances")["intention"], "connaissances_toutes")
        self.assertEqual(comprendre("Statistiques de la base")["intention"], "connaissances_stats")

    def test_followup_keeps_previous_subject(self):
        history = [{"role": "user", "content": "Explique Internet et le Web"}]
        resolved = contextualiser_suivi("Donne des exemples", history)
        self.assertIn("Internet et le Web", resolved)
        self.assertIn("exemples", resolved)

    def test_unknown_question_is_not_rewritten(self):
        question = "Explique la différence entre Internet et le Web"
        self.assertEqual(contextualiser_suivi(question, []), question)


if __name__ == "__main__":
    unittest.main()
