import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ANDROID = ROOT / "android-app"

class AndroidAppSourceTests(unittest.TestCase):
    def test_native_project_files_exist(self):
        self.assertTrue((ANDROID / "settings.gradle").is_file())
        self.assertTrue((ANDROID / "app/src/main/AndroidManifest.xml").is_file())
        self.assertTrue((ANDROID / "app/src/main/java/org/orion/assistant/MainActivity.kt").is_file())
        self.assertTrue((ANDROID / "app/src/main/java/org/orion/assistant/VoiceService.kt").is_file())
        self.assertTrue((ANDROID / "app/src/main/java/org/orion/assistant/core/NativeOrionEngine.kt").is_file())
        self.assertTrue((ANDROID / "app/src/main/java/org/orion/assistant/core/LocalMemoryStore.kt").is_file())

    def test_microphone_is_user_permission_and_foreground_service(self):
        manifest = (ANDROID / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn("android.permission.RECORD_AUDIO", manifest)
        self.assertIn('android:foregroundServiceType="microphone"', manifest)

    def test_chat_and_voice_use_embedded_native_engine(self):
        main = (ANDROID / "app/src/main/java/org/orion/assistant/MainActivity.kt").read_text(encoding="utf-8")
        service = (ANDROID / "app/src/main/java/org/orion/assistant/VoiceService.kt").read_text(encoding="utf-8")
        manifest = (ANDROID / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn("NativeOrionEngine", main)
        self.assertIn("engine.respond(message)", service)
        self.assertNotIn("127.0.0.1:8001", main + service)
        self.assertNotIn("python server.py", main + service)
        self.assertNotIn("android.permission.INTERNET", manifest)

    def test_voice_commands_and_offline_recognition(self):
        service = (ANDROID / "app/src/main/java/org/orion/assistant/VoiceService.kt").read_text(encoding="utf-8")
        self.assertIn('"orion veille"', service)
        self.assertIn('SpeechRecognizer.createOnDeviceSpeechRecognizer', service)
        self.assertIn('ACTION_STOP', service)

if __name__ == "__main__":
    unittest.main()
