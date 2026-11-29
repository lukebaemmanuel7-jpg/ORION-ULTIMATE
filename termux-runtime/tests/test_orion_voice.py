import sys
import unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_voice import VoiceEvent, VoiceState, VoicePrivacyPolicy, evaluate


class VoiceActivationTests(unittest.TestCase):
    def test_accented_wake(self):
        self.assertEqual(VoiceEvent.WAKE, evaluate("ORION, réveille-toi !").event)

    def test_optional_orion_prefix(self):
        self.assertEqual(VoiceEvent.WAKE, evaluate("Réveille-toi").event)

    def test_aliases(self):
        for phrase in ("Bonjour ORION", "Démarre ORION", "ORION écoute", "Active-toi ORION"):
            self.assertEqual(VoiceEvent.WAKE, evaluate(phrase).event, phrase)

    def test_command_suffix(self):
        self.assertEqual("quelle heure est il", evaluate("ORION réveille-toi, quelle heure est-il ?").command)

    def test_sleep_only_while_active(self):
        self.assertEqual(VoiceEvent.NONE, evaluate("ORION veille").event)
        self.assertEqual(VoiceEvent.SLEEP, evaluate("ORION mets-toi en veille", VoiceState.ACTIVE).event)

    def test_unrelated_speech_does_not_wake(self):
        self.assertEqual(VoiceState.STANDBY, evaluate("Bonjour, comment vas-tu ?").state)

    def test_microphone_requires_explicit_enable(self):
        policy = VoicePrivacyPolicy()
        self.assertFalse(policy.microphone_enabled)
        self.assertFalse(policy.enable_microphone(False))
        self.assertTrue(policy.enable_microphone(True))

    def test_actions_require_confirmation_and_clear_pending(self):
        policy = VoicePrivacyPolicy()
        policy.request_action("Envoyer un message")
        self.assertIsNone(policy.confirm_action(False))
        policy.request_action("Ouvrir une application")
        self.assertEqual("Ouvrir une application", policy.confirm_action(True))
        self.assertIsNone(policy.confirm_action(True))


if __name__ == "__main__":
    unittest.main()
