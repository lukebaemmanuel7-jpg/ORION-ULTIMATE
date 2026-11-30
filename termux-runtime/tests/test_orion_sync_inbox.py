import hashlib
import tempfile
import unittest
from pathlib import Path

from orion_sync_inbox import SQLiteSyncInboxStore


class TestOnlyCodec:
    """Non-cryptographic test double. Never use outside tests."""
    def encrypt(self, raw, aad):
        return 1, hashlib.sha256(aad).digest() + raw

    def decrypt(self, envelope, aad, version):
        if version != 1 or envelope[:32] != hashlib.sha256(aad).digest():
            raise ValueError("bad test envelope")
        return envelope[32:]


class SyncInboxTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.codec = TestOnlyCodec()
        self.path = Path(self.temp.name) / "inbox.db"
        self.store = SQLiteSyncInboxStore(
            self.path, encrypt=self.codec.encrypt, decrypt=self.codec.decrypt,
            capacity=2,
        )

    def tearDown(self):
        self.store.close()
        self.temp.cleanup()

    def test_stage_is_encrypted_and_survives_reopen(self):
        raw = b"opaque signed wire bytes"
        pending_id = self.store.stage(
            raw, sender_device_id="device-sender-01",
            sender_key_id="a" * 64, received_at=100,
        )
        self.store.close()
        database_bytes = self.path.read_bytes()
        self.assertNotIn(raw, database_bytes)
        self.store = SQLiteSyncInboxStore(
            self.path, encrypt=self.codec.encrypt, decrypt=self.codec.decrypt,
            capacity=2,
        )
        pending = self.store.list_pending()
        self.assertEqual(1, len(pending))
        self.assertEqual(pending_id, pending[0].pending_id)
        self.assertEqual(raw, pending[0].wire_message)

    def test_duplicate_is_idempotent_and_capacity_is_bounded(self):
        args = dict(sender_device_id="device-sender-01", sender_key_id="b" * 64)
        first = self.store.stage(b"wire-one", **args)
        self.assertEqual(first, self.store.stage(b"wire-one", **args))
        self.store.stage(b"wire-two", **args)
        with self.assertRaises(OverflowError):
            self.store.stage(b"wire-three", **args)

    def test_only_explicit_approval_can_mark_applied(self):
        pending_id = self.store.stage(
            b"wire-one", sender_device_id="device-sender-01",
            sender_key_id="c" * 64,
        )
        with self.assertRaises(PermissionError):
            self.store.mark(pending_id, state="APPLIED")
        self.assertTrue(self.store.mark(
            pending_id, state="APPLIED", explicitly_approved=True,
        ))
        self.assertFalse(self.store.mark(
            pending_id, state="REJECTED", explicitly_approved=True,
        ))
        self.assertEqual((), self.store.list_pending())

    def test_wrong_key_or_aad_fails_closed(self):
        pending_id = self.store.stage(
            b"wire-one", sender_device_id="device-sender-01",
            sender_key_id="d" * 64,
        )
        self.store.db.execute(
            "UPDATE sync_inbox SET ciphertext=? WHERE pending_id=?",
            (b"x" * 40, pending_id),
        )
        with self.assertRaises(ValueError):
            self.store.list_pending()


if __name__ == "__main__":
    unittest.main()
