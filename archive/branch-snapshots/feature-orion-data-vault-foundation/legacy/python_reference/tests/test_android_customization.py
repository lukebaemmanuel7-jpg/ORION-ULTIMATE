from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]

class AndroidCustomizationTests(unittest.TestCase):
    def test_custom_wake_phrase(self):
        source = (ROOT / 'android-app/app/src/main/java/org/orion/assistant/VoiceService.kt').read_text()
        self.assertIn('orion reveille-toi', source)
        self.assertIn('orion reveille toi', source)
        self.assertNotIn('val wake = Regex("\\\\borion\\\\b")', source)

    def test_sleep_commands(self):
        source = (ROOT / 'android-app/app/src/main/java/org/orion/assistant/VoiceService.kt').read_text()
        self.assertIn('orion veille', source)
        self.assertIn('orion endors-toi', source)

    def test_selectable_themes(self):
        source = (ROOT / 'android-app/app/src/main/java/org/orion/assistant/MainActivity.kt').read_text()
        for theme in ('JARVIS — holographique', 'Minimaliste', 'Cyberpunk', 'Clair', 'Terminal technique'):
            self.assertIn(theme, source)

    def test_device_permission_policy_documented(self):
        doc = (ROOT / 'android-app/APPAREILS_ET_AUTORISATIONS.md').read_text()
        self.assertIn('appareil par appareil', doc)
        self.assertIn('confirmation explicite', doc)

if __name__ == '__main__':
    unittest.main()
