import tempfile
import unittest
from pathlib import Path

from orion_sync_approval_inbox import SQLiteSyncApprovalInbox


class InboxTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.rows = {}
        def encrypt(raw, aad):
            key = 1
            return key, bytes(a ^ 0x5A for a in raw) + b"!"
        def decrypt(cipher, aad, version):
            if version != 1 or not cipher.endswith(b"!"):
                raise ValueError("bad ciphertext")
            return bytes(a ^ 0x5A for a in cipher[:-1])
        self.store = SQLiteSyncApprovalInbox(
            Path(self.temp.name) / "inbox.db", encrypt=encrypt, decrypt=decrypt)

    def tearDown(self):
        self.store.close()
        self.temp.cleanup()

    def test_empty_store_and_capacity(self):
        self.assertEqual(self.store.list_pending(), [])
        self.assertEqual(self.store.count(), 0)

    def test_aead_provider_is_mandatory(self):
        with self.assertRaises(ValueError):
            SQLiteSyncApprovalInbox(Path(self.temp.name) / "bad.db",
                                    encrypt=None, decrypt=None)

    def test_symlink_database_rejected(self):
        target = Path(self.temp.name) / "target"
        target.write_text("x")
        link = Path(self.temp.name) / "link"
        link.symlink_to(target)
        with self.assertRaises(ValueError):
            SQLiteSyncApprovalInbox(link, encrypt=lambda a,b:(1,b"x"),
                                    decrypt=lambda a,b,c:b"x")


if __name__ == "__main__":
    unittest.main()
