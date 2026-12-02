import hashlib
import tempfile
import unittest
from pathlib import Path

from orion_sync_inbox import SQLiteSyncInboxStore, SQLiteSyncOutboxStore

class TestOnlyCodec:
    """Test fixture only; production must inject a vetted AEAD codec."""
    def encrypt(self, data):
        return b"TEST:" + data
    def decrypt(self, data):
        if not data.startswith(b"TEST:"):
            raise ValueError("invalid test envelope")
        return data[5:]

class SyncInboxTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.codec = TestOnlyCodec()
        self.store = SQLiteSyncInboxStore(Path(self.temp.name) / "inbox.db",
            encrypt=self.codec.encrypt, decrypt=self.codec.decrypt)

    def tearDown(self):
        self.store.close()
        self.temp.cleanup()

    def test_stage_is_durable_and_deduplicated(self):
        wire = b"signed-message"
        first = self.store.stage(wire, sender_device_id="peer", sender_key_id="key")
        second = self.store.stage(wire, sender_device_id="peer", sender_key_id="key")
        self.assertEqual(first, second)
        pending = self.store.list_pending()
        self.assertEqual(1, len(pending))
        self.assertEqual(wire, pending[0].wire_message)

    def test_remove_and_invalid_limits(self):
        pending_id = self.store.stage(b"wire", sender_device_id="peer", sender_key_id="key")
        self.assertTrue(self.store.remove(pending_id))
        self.assertFalse(self.store.remove(pending_id))
        with self.assertRaises(ValueError):
            self.store.list_pending(0)

    def test_outbox_retries_until_acknowledged(self):
        outbox = SQLiteSyncOutboxStore(Path(self.temp.name) / "outbox.db",
            encrypt=self.codec.encrypt, decrypt=self.codec.decrypt)
        try:
            outbox.enqueue("batch-01", "peer-01", b"signed encrypted wire")
            pending = outbox.next_pending("peer-01")
            self.assertEqual(("batch-01", b"signed encrypted wire"), pending)
            # A transport retry returns the same pending record.
            self.assertEqual(pending, outbox.next_pending("peer-01"))
            self.assertTrue(outbox.acknowledge("batch-01"))
            self.assertIsNone(outbox.next_pending("peer-01"))
        finally:
            outbox.close()

    def test_ciphertext_tampering_is_detected(self):
        pending_id = self.store.stage(b"wire", sender_device_id="peer", sender_key_id="key")
        self.store.db.execute("UPDATE pending_sync SET encrypted_wire=? WHERE pending_id=?",
            (b"tampered", pending_id))
        with self.assertRaises(ValueError):
            self.store.list_pending()

if __name__ == "__main__":
    unittest.main()
