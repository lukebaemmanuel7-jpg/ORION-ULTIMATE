import subprocess
import unittest

from orion_voice_adapter import TermuxVoiceAdapter


class VoiceAdapterTests(unittest.TestCase):
    def test_microphone_requires_explicit_enablement(self):
        adapter = TermuxVoiceAdapter(
            command_runner=lambda *a, **k: self.fail("must not invoke microphone"),
            executable_finder=lambda _name: "/usr/bin/termux-speech-to-text",
        )
        with self.assertRaises(PermissionError):
            adapter.listen_once()

    def test_microphone_consent_rejects_coerced_values(self):
        adapter = TermuxVoiceAdapter(
            command_runner=lambda *a, **k: self.fail("must not invoke microphone"),
            executable_finder=lambda _name: "/usr/bin/termux-speech-to-text",
        )
        for invalid in ("false", "true", 0, 1, None):
            with self.subTest(value=invalid):
                with self.assertRaises(TypeError):
                    adapter.set_microphone_enabled(invalid)
                self.assertFalse(adapter.microphone_enabled)

    def test_auto_recognition_works_without_language_flag(self):
        calls = []
        def runner(command, **kwargs):
            calls.append(command)
            return subprocess.CompletedProcess(command, 0, stdout="Bonjour", stderr="")
        adapter = TermuxVoiceAdapter(runner, lambda _name: "/usr/bin/termux-speech-to-text")
        adapter.set_microphone_enabled(True)
        self.assertEqual(adapter.listen_once(language="auto"), "Bonjour")
        self.assertEqual(calls, [["/usr/bin/termux-speech-to-text"]])

    def test_explicit_language_is_refused_when_installed_cli_lacks_support(self):
        calls = []
        def runner(command, **kwargs):
            calls.append(command)
            return subprocess.CompletedProcess(command, 0, stdout="Usage: termux-speech-to-text", stderr="")
        adapter = TermuxVoiceAdapter(runner, lambda _name: "/usr/bin/termux-speech-to-text")
        adapter.set_microphone_enabled(True)
        with self.assertRaises(RuntimeError):
            adapter.listen_once(language="fr")
        self.assertEqual(calls, [["/usr/bin/termux-speech-to-text", "-h"]])

    def test_explicit_language_is_passed_when_cli_advertises_support(self):
        calls = []
        def runner(command, **kwargs):
            calls.append(command)
            if command[-1] == "-h":
                return subprocess.CompletedProcess(command, 0, stdout="Usage: termux-speech-to-text [-l language]", stderr="")
            return subprocess.CompletedProcess(command, 0, stdout="Hello", stderr="")
        adapter = TermuxVoiceAdapter(runner, lambda _name: "/usr/bin/termux-speech-to-text")
        adapter.set_microphone_enabled(True)
        self.assertEqual(adapter.listen_once(language="en"), "Hello")
        self.assertEqual(calls[-1], ["/usr/bin/termux-speech-to-text", "-l", "en"])

    def test_synthesis_selects_requested_language(self):
        calls = []
        def runner(command, **kwargs):
            calls.append(command)
            return subprocess.CompletedProcess(command, 0, stdout="", stderr="")
        adapter = TermuxVoiceAdapter(runner, lambda name: "/usr/bin/" + name)
        self.assertTrue(adapter.speak_as("qa-01", "Ready", language="en"))
        self.assertEqual(calls[0][0:3], ["/usr/bin/termux-tts-speak", "-l", "en"])


if __name__ == "__main__":
    unittest.main()
