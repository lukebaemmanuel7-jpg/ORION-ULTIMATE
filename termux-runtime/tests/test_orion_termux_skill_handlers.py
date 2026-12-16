import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import patch

from orion_skills import SkillCapability
from orion_termux_skill_handlers import build_default_skill_handlers, default_skill_permission


class DefaultTermuxSkillHandlerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.runtime = types.SimpleNamespace(
            data_root=Path(self.temp.name),
            memory=types.SimpleNamespace(personal_memory_enabled=False),
            model=types.SimpleNamespace(health=lambda: True),
            _last_document=None,
            search_web=lambda _query: types.SimpleNamespace(response=types.SimpleNamespace(results=[])),
            speak=lambda _text: True,
        )
        self.handlers = build_default_skill_handlers(self.runtime)

    def tearDown(self):
        self.temp.cleanup()

    def test_device_status_is_bounded_and_available(self):
        result = self.handlers[SkillCapability.DEVICE_STATUS]({})
        self.assertIn("Système:", result)
        self.assertLessEqual(len(result), 1_100)

    def test_open_app_uses_argument_list_without_shell(self):
        self.runtime.handlers = self.handlers
        with patch("orion_termux_skill_handlers._android_am", return_value="/system/bin/am"), \
             patch("orion_termux_skill_handlers.subprocess.run", return_value=types.SimpleNamespace(returncode=0)) as run:
            result = self.handlers[SkillCapability.OPEN_APP]({"package_name": "com.example.app"})
        self.assertIn("Android", result)
        args, kwargs = run.call_args
        self.assertIsInstance(args[0], list)
        self.assertEqual("com.example.app", args[0][-1])
        self.assertNotIn("shell", kwargs)

    def test_personal_memory_write_requires_feature_toggle(self):
        self.assertFalse(default_skill_permission(self.runtime, SkillCapability.MEMORY_SAVE_EXPLICIT))
        self.assertTrue(default_skill_permission(self.runtime, SkillCapability.DEVICE_STATUS))

    def test_open_app_refuses_when_android_activity_manager_is_missing(self):
        with patch("orion_termux_skill_handlers._android_am", return_value=None):
            with self.assertRaises(FileNotFoundError):
                self.handlers[SkillCapability.OPEN_APP]({"package_name": "com.example.app"})

    def test_explicit_memory_handler_refuses_without_reporting_a_successful_write(self):
        with self.assertRaises(PermissionError):
            self.handlers[SkillCapability.MEMORY_SAVE_EXPLICIT]({
                "subject": "Projet", "content": "Information"
            })

    def test_explicit_memory_handler_reports_storage_rejection_as_failure(self):
        self.runtime.memory.personal_memory_enabled = True
        self.runtime.memory.remember_explicit_personal = lambda *_args, **_kwargs: False
        with self.assertRaises(RuntimeError):
            self.handlers[SkillCapability.MEMORY_SAVE_EXPLICIT]({
                "subject": "Projet", "content": "Information"
            })

    def test_model_status_does_not_confuse_health_ping_with_inference(self):
        result = self.handlers[SkillCapability.MODEL_STATUS]({})
        self.assertIn("pas encore vérifiée", result)


if __name__ == "__main__":
    unittest.main()
