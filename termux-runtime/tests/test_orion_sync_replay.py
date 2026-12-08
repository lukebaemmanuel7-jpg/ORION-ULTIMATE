import tempfile
import unittest
from pathlib import Path

from orion_sync_replay import PeerScopedReplayGuard, SQLiteReplayGuard


class SQLiteReplayGuardTests(unittest.TestCase):
    def test_sequence_state_survives_restart_and_rejects_replay(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "replay.db"
            guard = SQLiteReplayGuard(path)
            self.assertTrue(guard.accept("0123456789abcdef", 0))
            self.assertTrue(guard.accept("0123456789abcdef", 2))
            self.assertFalse(guard.accept("0123456789abcdef", 1))
            guard.close()

            restored = SQLiteReplayGuard(path)
            try:
                self.assertFalse(restored.accept("0123456789abcdef", 2))
                self.assertTrue(restored.accept("0123456789abcdef", 3))
            finally:
                restored.close()

    def test_large_initial_and_forward_gaps_fail_closed(self):
        with tempfile.TemporaryDirectory() as root:
            guard = SQLiteReplayGuard(Path(root) / "replay.db", max_future_gap=8)
            try:
                self.assertFalse(guard.accept("0123456789abcdef", 8))
                self.assertTrue(guard.accept("0123456789abcdef", 0))
                self.assertFalse(guard.accept("0123456789abcdef", 9))
            finally:
                guard.close()

    def test_invalid_session_and_sequence_are_rejected(self):
        with tempfile.TemporaryDirectory() as root:
            guard = SQLiteReplayGuard(Path(root) / "replay.db")
            try:
                self.assertFalse(guard.accept("short", 0))
                self.assertFalse(guard.accept("0123456789abcdef", True))
                self.assertFalse(guard.accept("0123456789abcdef", -1))
            finally:
                guard.close()

    def test_peer_scoped_guard_separates_same_session_id_across_peers(self):
        with tempfile.TemporaryDirectory() as root:
            store = SQLiteReplayGuard(Path(root) / "replay.db")
            try:
                peer_a = PeerScopedReplayGuard(store, "device-peer-A")
                peer_b = PeerScopedReplayGuard(store, "device-peer-B")
                session = "0123456789abcdef"
                self.assertTrue(peer_a.accept(session, 0))
                self.assertTrue(peer_b.accept(session, 0))
                self.assertFalse(peer_a.accept(session, 0))
                self.assertTrue(peer_a.accept(session, 1))
            finally:
                store.close()

    def test_forgetting_session_requires_explicit_approval(self):
        with tempfile.TemporaryDirectory() as root:
            guard = SQLiteReplayGuard(Path(root) / "replay.db")
            try:
                self.assertTrue(guard.accept("0123456789abcdef", 0))
                self.assertFalse(guard.forget("0123456789abcdef"))
                self.assertTrue(guard.forget("0123456789abcdef", explicitly_approved=True))
                self.assertTrue(guard.accept("0123456789abcdef", 0))
            finally:
                guard.close()


if __name__ == "__main__":
    unittest.main()
