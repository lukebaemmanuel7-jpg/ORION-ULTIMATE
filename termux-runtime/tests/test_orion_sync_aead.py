import tempfile
import unittest
from pathlib import Path

from orion_sync_aead import (AesGcmSyncCipher, open_encrypted_sync_journal, open_passphrase_protected_sync_journal)
from orion_sync_journal import SQLiteSyncJournalStore, SyncJournalEntry, SyncState


class AesGcmSyncCipherTests(unittest.TestCase):
    def setUp(self):
        self.keys = {1: b"1" * 32, 2: b"2" * 32}
        self.active = 1
        self.cipher = AesGcmSyncCipher(
            active_key_version=lambda: self.active,
            key_resolver=lambda version: self.keys[version],
        )

    def test_round_trip_and_randomized_nonce(self):
        aad = b"ORION-SYNC-JOURNAL-V1\nbatch-00000001"
        version, first = self.cipher.encrypt(b"private metadata", aad)
        _, second = self.cipher.encrypt(b"private metadata", aad)
        self.assertEqual(1, version)
        self.assertNotEqual(first, second)
        self.assertEqual(b"private metadata", self.cipher.decrypt(first, aad, version))

    def test_authentication_rejects_tampering_and_wrong_aad(self):
        aad = b"entry-A"
        version, envelope = self.cipher.encrypt(b"payload", aad)
        changed = envelope[:-1] + bytes([envelope[-1] ^ 1])
        with self.assertRaises(ValueError):
            self.cipher.decrypt(changed, aad, version)
        with self.assertRaises(ValueError):
            self.cipher.decrypt(envelope, b"entry-B", version)

    def test_old_key_versions_remain_readable_after_rotation(self):
        aad = b"entry-rotation"
        version, envelope = self.cipher.encrypt(b"old record", aad)
        self.active = 2
        new_version, new_envelope = self.cipher.encrypt(b"new record", aad)
        self.assertEqual(2, new_version)
        self.assertEqual(b"old record", self.cipher.decrypt(envelope, aad, version))
        self.assertEqual(b"new record", self.cipher.decrypt(new_envelope, aad, new_version))

    def test_invalid_key_length_fails_closed(self):
        bad = AesGcmSyncCipher(
            active_key_version=lambda: 7,
            key_resolver=lambda _: b"too-short",
        )
        with self.assertRaises(ValueError):
            bad.encrypt(b"payload", b"aad")

    def test_cipher_integrates_with_sqlite_sync_journal(self):
        with tempfile.TemporaryDirectory() as root:
            cipher = AesGcmSyncCipher(
                active_key_version=lambda: self.active,
                key_resolver=lambda version: self.keys[version],
            )
            store = SQLiteSyncJournalStore(
                Path(root) / "journal.db",
                encrypt=cipher.encrypt,
                decrypt=cipher.decrypt,
            )
            entry = SyncJournalEntry(
                entry_id="batch-aead-0001",
                peer_device_id="device-peer-001",
                batch_index=0,
                batch_digest="b" * 64,
                item_ids=("memory-001",),
                state=SyncState.PENDING,
                attempts=0,
                created_at=100,
                updated_at=100,
                next_attempt_at=100,
            )
            try:
                self.assertTrue(store.put(entry))
                self.assertEqual(entry, store.load_all()[0])
            finally:
                store.close()

    def test_factory_builds_encrypted_journal_without_default_key_source(self):
        with tempfile.TemporaryDirectory() as root:
            store = open_encrypted_sync_journal(
                Path(root) / "journal.db",
                active_key_version=lambda: self.active,
                key_resolver=lambda version: self.keys[version],
            )
            entry = SyncJournalEntry(
                entry_id="batch-factory-0001",
                peer_device_id="device-peer-001",
                batch_index=1,
                batch_digest="c" * 64,
                item_ids=("knowledge-001",),
                state=SyncState.PENDING,
                attempts=0,
                created_at=100,
                updated_at=100,
                next_attempt_at=100,
            )
            try:
                self.assertTrue(store.put(entry))
                self.assertEqual(entry, store.load_all()[0])
            finally:
                store.close()


    def test_passphrase_keyring_composes_with_encrypted_sqlite_journal(self):
        with tempfile.TemporaryDirectory() as root:
            root = Path(root)
            store, keyring = open_passphrase_protected_sync_journal(
                root / "journal.db", root / "keyring.json",
                "correct-horse-battery-staple", initialize_if_missing=True,
            )
            entry = SyncJournalEntry(
                entry_id="batch-passphrase-0001",
                peer_device_id="device-peer-001",
                batch_index=0,
                batch_digest="d" * 64,
                item_ids=("memory-002",),
                state=SyncState.PENDING,
                attempts=0,
                created_at=100,
                updated_at=100,
                next_attempt_at=100,
            )
            try:
                self.assertTrue(store.put(entry))
                self.assertEqual([entry], store.load_all())
                self.assertEqual(2, keyring.rotate())
                self.assertEqual([entry], store.load_all())
            finally:
                store.close()
                keyring.lock()

    def test_invalid_tag_or_short_envelope_fails_closed(self):
        with self.assertRaises(ValueError):
            self.cipher.decrypt(b"short", b"aad", 1)


if __name__ == "__main__":
    unittest.main()
