import os
import unittest
from pathlib import Path
from unittest.mock import patch

from maintenance import _topics, _scan_roots


class MaintenanceConfigurationTests(unittest.TestCase):
    def test_topics_are_bounded_and_deduplicated(self):
        with patch.dict(os.environ, {"ORION_WEEKLY_RESEARCH_TOPICS": "IA; Android;IA; x"}):
            self.assertEqual(_topics(), ["IA", "Android"])

    def test_scan_roots_reject_missing_path(self):
        with patch.dict(os.environ, {"ORION_SCAN_DIRS": "/definitely/not/a/real/path"}):
            self.assertEqual(_scan_roots(), [])

    def test_scan_roots_accept_existing_home_child(self):
        candidate = Path.home() / "orion-maintenance-test"
        candidate.mkdir(exist_ok=True)
        try:
            with patch.dict(os.environ, {"ORION_SCAN_DIRS": str(candidate)}):
                self.assertEqual(_scan_roots(), [candidate.resolve()])
        finally:
            candidate.rmdir()

    def test_scan_roots_reject_shared_storage_root(self):
        shared = Path.home() / "storage" / "shared"
        if not shared.exists():
            self.skipTest("Termux shared storage is not configured in this environment")
        with patch.dict(os.environ, {"ORION_SCAN_DIRS": str(shared)}):
            self.assertEqual(_scan_roots(), [])


if __name__ == "__main__":
    unittest.main()
