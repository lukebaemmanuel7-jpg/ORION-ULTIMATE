import tempfile
import unittest
from pathlib import Path

from orion_sync_replay_store import SQLiteReplayGuard


class PersistentReplayGuardTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.path = Path(self.temp.name) / "replay.db"

    def tearDown(self):
        self.temp.cleanup()

    def test_sequence_survives_reopen(self):
        guard = SQLiteReplayGuard(self.path)
        self.assertTrue(guard.accept("session-1234567890", 0))
        self.assertTrue(guard.accept("session-1234567890", 1))
        guard.close()
        reopened = SQLiteReplayGuard(self.path)
        self.assertFalse(reopened.accept("session-1234567890", 1))
        self.assertFalse(reopened.accept("session-1234567890", 0))
        self.assertTrue(reopened.accept("session-1234567890", 2))
        reopened.close()

    def test_gap_is_bounded(self):
        guard = SQLiteReplayGuard(self.path, max_future_gap=4)
        self.assertFalse(guard.accept("session-1234567890", 4))
        self.assertTrue(guard.accept("session-1234567890", 3))
        self.assertFalse(guard.accept("session-1234567890", 8))
        guard.close()

    def test_session_capacity_fails_closed(self):
        guard = SQLiteReplayGuard(self.path, max_sessions=1)
        self.assertTrue(guard.accept("session-1234567890", 0))
        self.assertFalse(guard.accept("session-2234567890", 0))
        guard.close()

    def test_symlink_path_rejected(self):
        target = Path(self.temp.name) / "target"
        target.write_text("x")
        link = Path(self.temp.name) / "link"
        link.symlink_to(target)
        with self.assertRaises(ValueError):
            SQLiteReplayGuard(link)


if __name__ == "__main__":
    unittest.main()
