"""Tests du planificateur et de ses contrôles de sécurité."""
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from modules.task_engine import engine
from modules.security_gateway import gateway


class TaskEngineTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        root = Path(self.temp.name)
        self.db = root / "tasks" / "tasks.sqlite3"
        self.security = root / "security"
        self.patches = [
            patch.object(engine, "DB_PATH", self.db),
            patch.object(gateway, "DATA_DIR", self.security),
        ]
        for item in self.patches:
            item.start()

    def tearDown(self):
        for item in reversed(self.patches):
            item.stop()
        self.temp.cleanup()

    def test_regular_request_creates_plan(self):
        result = engine.planifier("Explique les bases des télécommunications")
        self.assertEqual(result["status"], "success")
        self.assertEqual(result["plan"]["status"], "planned")
        self.assertTrue(result["plan"]["steps"])

    def test_external_action_requires_approval_but_is_not_executed(self):
        result = engine.planifier("Publie le rapport")
        self.assertEqual(result["status"], "success")
        step = result["plan"]["steps"][-1]
        self.assertTrue(step["requires_approval"])
        self.assertEqual(step["execution"], "not_executed")

    def test_sensitive_credentials_are_rejected_accent_insensitively(self):
        result = engine.planifier("Enregistre mon mot de passe")
        self.assertEqual(result["status"], "blocked")


if __name__ == "__main__":
    unittest.main()
