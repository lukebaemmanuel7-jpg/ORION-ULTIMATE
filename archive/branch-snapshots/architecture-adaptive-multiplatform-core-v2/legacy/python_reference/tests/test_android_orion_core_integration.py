from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
ANDROID = ROOT.parent.parent / "android-app" / "app" / "src" / "main" / "java" / "com" / "orion" / "assistant"


class AndroidOrionCoreIntegrationTests(unittest.TestCase):
    def test_single_core_is_used_by_ui_and_voice_service(self):
        core = ANDROID / "core" / "OrionCore.kt"
        activity = ANDROID / "MainActivity.kt"
        voice = ANDROID / "VoiceService.kt"
        self.assertTrue(core.is_file())
        self.assertIn("OrionCore.get(applicationContext)", activity.read_text(encoding="utf-8"))
        self.assertIn("core.respond(prompt)", activity.read_text(encoding="utf-8"))
        self.assertIn("OrionCore.get(applicationContext)", voice.read_text(encoding="utf-8"))
        self.assertIn("orionCore.respond(message)", voice.read_text(encoding="utf-8"))

    def test_activity_reuses_core_subsystems_instead_of_creating_parallel_instances(self):
        source = (ANDROID / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn("val core = OrionCore.get(applicationContext)", source)
        self.assertNotIn("NativeOrionEngine(this)", source)
        self.assertNotIn("DocumentStore(this)", source)
        self.assertNotIn("GgufModelStore(this)", source)

    def test_shared_core_uses_memory_documents_and_gguf(self):
        source = (ANDROID / "core" / "OrionCore.kt").read_text(encoding="utf-8")
        for required in ("NativeOrionEngine", "GgufModelStore", "DocumentStore", "LlamaCppBridge.shared", "memory.saveConversationEntry", "isMemoryCommand"):
            self.assertIn(required, source)

    def test_activity_does_not_unload_engine_when_destroyed(self):
        source = (ANDROID / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertNotIn("override fun onDestroy()", source)
        self.assertNotIn("llama.unload()", source)


if __name__ == "__main__":
    unittest.main()
