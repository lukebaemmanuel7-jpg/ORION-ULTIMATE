import sys
import unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_voice import VoiceEvent, VoiceState, VoicePrivacyPolicy, evaluate
from orion_voice_adapter import TermuxVoiceAdapter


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

    def test_termux_adapter_never_listens_without_consent(self):
        adapter = TermuxVoiceAdapter(executable_finder=lambda _: "/fake/speech")
        with self.assertRaises(PermissionError):
            adapter.listen_once()

    def test_termux_adapter_uses_argument_array_and_bounded_output(self):
        calls = []
        class Result:
            stdout = "bonjour ORION"
        def runner(args, **kwargs):
            calls.append((args, kwargs))
            return Result()
        adapter = TermuxVoiceAdapter(
            command_runner=runner,
            executable_finder=lambda name: "/fake/" + name,
        )
        adapter.set_microphone_enabled(True)
        self.assertEqual("bonjour ORION", adapter.listen_once())
        self.assertEqual(["/fake/termux-speech-to-text"], calls[0][0])
        self.assertNotIn("shell", calls[0][1])
        self.assertTrue(adapter.speak("Bonjour"))
        self.assertEqual("/fake/termux-tts-speak", calls[1][0][0])


if __name__ == "__main__":
    unittest.main()
