import tempfile
import unittest
from pathlib import Path

from orion_sync_inbox import SQLiteReplayGuard, SQLiteSyncInboxStore


class TestOnlyCodec:
    """Reversible test fixture only; never use as production encryption."""
    @staticmethod
    def encrypt(value: bytes) -> bytes:
        return b"TEST-CODEC:" + value[::-1]

    @staticmethod
    def decrypt(value: bytes) -> bytes:
        prefix = b"TEST-CODEC:"
        if not value.startswith(prefix):
            raise ValueError("invalid test envelope")
        return value[len(prefix):][::-1]


class SyncInboxTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.store = SQLiteSyncInboxStore(
            Path(self.temp.name) / "inbox.db",
            encrypt=TestOnlyCodec.encrypt,
            decrypt=TestOnlyCodec.decrypt,
        )

    def tearDown(self):
        self.store.close()
        self.temp.cleanup()

    def test_stage_is_durable_and_deduplicated(self):
        raw = b"signed-wire-envelope"
        first = self.store.stage(raw, sender_device_id="peer", sender_key_id="key")
        second = self.store.stage(raw, sender_device_id="peer", sender_key_id="key")
        pending = self.store.list_pending()
        self.assertEqual(first, second)
        self.assertEqual(1, len(pending))
        self.assertEqual(raw, pending[0].wire_message)

    def test_remove_pending_envelope(self):
        pending_id = self.store.stage(b"wire", sender_device_id="peer", sender_key_id="key")
        self.assertTrue(self.store.remove(pending_id))
        self.assertEqual((), self.store.list_pending())

    def test_sqlite_replay_guard_survives_store_reopen(self):
        guard = SQLiteReplayGuard(self.store)
        session = "0123456789abcdef"
        self.assertTrue(guard.accept("peer", session, 4))
        self.assertFalse(guard.accept("peer", session, 4))
        self.assertFalse(guard.accept("peer", session, 3))

        database_path = Path(self.temp.name) / "inbox.db"
        self.store.close()
        self.store = SQLiteSyncInboxStore(
            database_path,
            encrypt=TestOnlyCodec.encrypt,
            decrypt=TestOnlyCodec.decrypt,
        )
        restarted_guard = SQLiteReplayGuard(self.store)
        self.assertFalse(restarted_guard.accept("peer", session, 4))
        self.assertFalse(restarted_guard.accept("peer", session, 2))
        self.assertTrue(restarted_guard.accept("peer", session, 5))

    def test_sqlite_replay_guard_rejects_invalid_sequence_values(self):
        guard = SQLiteReplayGuard(self.store)
        self.assertFalse(guard.accept("", "0123456789abcdef", 0))
        self.assertFalse(guard.accept("peer", "short", 0))
        self.assertFalse(guard.accept("peer", "0123456789abcdef", True))
        self.assertFalse(guard.accept("peer", "0123456789abcdef", -1))

    def test_invalid_codec_or_input_is_rejected(self):
        with self.assertRaises(ValueError):
            self.store.stage(b"", sender_device_id="peer", sender_key_id="key")
        with self.assertRaises(ValueError):
            self.store.list_pending(0)


if __name__ == "__main__":
    unittest.main()
