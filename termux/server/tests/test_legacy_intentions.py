import unittest

from modules.legacy_intentions import comprendre
from modules.conversation_context import contextualiser_suivi


class LegacyIntentionsTests(unittest.TestCase):
    def test_greeting(self):
        self.assertEqual(comprendre("Bonjour ORION")["intention"], "salutation")

    def test_greeting_does_not_swallow_question(self):
        self.assertEqual(
            comprendre("Bonjour ORION, explique-moi Internet")["intention"],
            "inconnu",
        )

    def test_identity(self):
        self.assertEqual(comprendre("Présente-toi")["intention"], "identite")

    def test_time(self):
        self.assertEqual(comprendre("Quelle heure est-il ?")["intention"], "heure")

    def test_memory_prefix(self):
        result = comprendre("Souviens-toi que mon projet se nomme ORION")
        self.assertEqual(result["intention"], "retenir")
        self.assertIn("mon projet", result["parametres"]["contenu"])

    def test_learn_requires_clarification(self):
        self.assertTrue(comprendre("Apprends que informatique | réseaux")["clarification"])

    def test_followup_uses_previous_topic(self):
        history = [{"role": "user", "content": "Explique Internet et le Web"}]
        result = contextualiser_suivi("Donne des exemples", history)
        self.assertIn("Internet et le Web", result)
        self.assertIn("exemples", result)

    def test_unrecognized_message_is_unchanged(self):
        message = "Explique la différence entre Internet et le Web"
        self.assertEqual(contextualiser_suivi(message, []), message)


if __name__ == "__main__":
    unittest.main()
