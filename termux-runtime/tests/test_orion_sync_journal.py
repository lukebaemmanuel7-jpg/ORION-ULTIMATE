"""Journal behavior tests use a stub; confidentiality test uses real AES-256-GCM."""
import sqlite3
import tempfile
import unittest
from pathlib import Path

from orion_sync_aead import AesGcmSyncCipher
from orion_sync_journal import SQLiteSyncJournalStore, SyncJournalEntry, SyncState


def stub_encrypt(clear, aad):
    return 1, b"TEST-SEALED:" + clear[::-1] + b":" + aad


def stub_decrypt(cipher, aad, version):
    if version != 1 or not cipher.startswith(b"TEST-SEALED:") or not cipher.endswith(b":" + aad):
        raise ValueError("test envelope authentication failed")
    return cipher[len(b"TEST-SEALED:"):-len(aad)-1][::-1]


def sample(entry_id="batch-00000001"):
    return SyncJournalEntry(
        entry_id=entry_id,
        peer_device_id="device-peer-001",
        batch_index=0,
        batch_digest="a" * 64,
        item_ids=("memory-001", "document-001"),
        state=SyncState.PENDING,
        attempts=0,
        created_at=100,
        updated_at=100,
        next_attempt_at=100,
    )


class SQLiteSyncJournalStoreTests(unittest.TestCase):
    def test_persists_encrypted_entry_across_reopen(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "data" / "sync" / "journal.db"
            # A reversible test envelope contains plaintext by design. Use the
            # production AEAD adapter here so this test actually verifies
            # confidentiality at rest rather than testing the stub's encoding.
            keys = {1: b"j" * 32}
            codec = AesGcmSyncCipher(
                active_key_version=lambda: 1,
                key_resolver=lambda version: keys[version],
            )
            first = SQLiteSyncJournalStore(
                path, encrypt=codec.encrypt, decrypt=codec.decrypt,
            )
            self.assertTrue(first.put(sample()))
            first.close()
            second = SQLiteSyncJournalStore(
                path, encrypt=codec.encrypt, decrypt=codec.decrypt,
            )
            try:
                self.assertEqual(sample(), second.load_all()[0])
                self.assertEqual(1, second.count())
                raw = sqlite3.connect(path)
                try:
                    row = raw.execute(
                        "SELECT payload_cipher FROM sync_journal WHERE entry_id = ?",
                        ("batch-00000001",),
                    ).fetchone()
                    self.assertIsNotNone(row)
                    self.assertNotIn(b"device-peer-001", row[0])
                    self.assertNotIn(b"a" * 64, row[0])
                finally:
                    raw.close()
                self.assertTrue(second.remove("batch-00000001"))
                self.assertEqual([], second.load_all())
                self.assertEqual(0, second.count())
            finally:
                second.close()


    def test_outbox_state_machine_and_bounded_retry_backoff(self):
        with tempfile.TemporaryDirectory() as root:
            store = SQLiteSyncJournalStore(
                Path(root) / "journal.db", encrypt=test_encrypt, decrypt=test_decrypt
            )
            try:
                self.assertTrue(store.put(sample()))
                self.assertTrue(store.transition(
                    "batch-00000001", expected_states=(SyncState.PENDING,),
                    new_state=SyncState.IN_FLIGHT, now=100,
                ))
                entry = store.load_all()[0]
                self.assertEqual(SyncState.IN_FLIGHT, entry.state)
                self.assertEqual(1, entry.attempts)
                self.assertTrue(store.transition(
                    "batch-00000001", expected_states=(SyncState.IN_FLIGHT,),
                    new_state=SyncState.FAILED, now=101, error_code="NET_TIMEOUT",
                ))
                failed = store.load_all()[0]
                self.assertEqual(SyncState.FAILED, failed.state)
                self.assertEqual(161, failed.next_attempt_at)
                self.assertFalse(store.transition(
                    "batch-00000001", expected_states=(SyncState.FAILED,),
                    new_state=SyncState.IN_FLIGHT, now=160,
                ))
                self.assertTrue(store.transition(
                    "batch-00000001", expected_states=(SyncState.FAILED,),
                    new_state=SyncState.IN_FLIGHT, now=161,
                ))
                self.assertTrue(store.transition(
                    "batch-00000001", expected_states=(SyncState.IN_FLIGHT,),
                    new_state=SyncState.ACKNOWLEDGED, now=162,
                ))
                acknowledged = store.load_all()[0]
                self.assertEqual(SyncState.ACKNOWLEDGED, acknowledged.state)
                self.assertFalse(store.transition(
                    "batch-00000001", expected_states=(SyncState.ACKNOWLEDGED,),
                    new_state=SyncState.IN_FLIGHT, now=163,
                ))
            finally:
                store.close()

    def test_corrupt_ciphertext_fails_closed(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "journal.db"
            store = SQLiteSyncJournalStore(path, encrypt=test_encrypt, decrypt=test_decrypt)
            try:
                self.assertTrue(store.put(sample()))
                store._db.execute(
                    "UPDATE sync_journal SET payload_cipher = ? WHERE entry_id = ?",
                    (b"damaged", "batch-00000001"),
                )
                with self.assertRaises(ValueError):
                    store.load_all()
            finally:
                store.close()

    def test_capacity_is_enforced_transactionally(self):
        with tempfile.TemporaryDirectory() as root:
            store = SQLiteSyncJournalStore(
                Path(root) / "journal.db", encrypt=test_encrypt, decrypt=test_decrypt, capacity=1
            )
            try:
                self.assertTrue(store.put(sample()))
                self.assertFalse(store.put(sample("batch-00000002")))
                self.assertEqual(1, len(store.load_all()))
            finally:
                store.close()

    def test_malformed_unhashable_item_is_rejected_without_exception(self):
        with tempfile.TemporaryDirectory() as root:
            store = SQLiteSyncJournalStore(
                Path(root) / "journal.db", encrypt=test_encrypt, decrypt=test_decrypt
            )
            try:
                malformed = sample().__class__(
                    entry_id="batch-malformed-01",
                    peer_device_id="device-peer-001",
                    batch_index=0,
                    batch_digest="a" * 64,
                    item_ids=(["not", "hashable"],),
                    state=SyncState.PENDING,
                    attempts=0,
                    created_at=100,
                    updated_at=100,
                    next_attempt_at=100,
                )
                self.assertFalse(store.put(malformed))
                self.assertEqual([], store.load_all())
            finally:
                store.close()


    def test_recovery_moves_only_stale_in_flight_rows_to_failed(self):
        with tempfile.TemporaryDirectory() as root:
            store = SQLiteSyncJournalStore(
                Path(root) / "journal.db", encrypt=test_encrypt, decrypt=test_decrypt
            )
            try:
                self.assertTrue(store.put(sample()))
                self.assertTrue(store.transition(
                    "batch-00000001", expected_states=(SyncState.PENDING,),
                    new_state=SyncState.IN_FLIGHT, now=100,
                ))
                self.assertEqual((), store.recover_interrupted(
                    now=200, stale_after_seconds=120,
                ))
                recovered = store.recover_interrupted(
                    now=300, stale_after_seconds=120,
                )
                self.assertEqual(("batch-00000001",), recovered)
                row = store.load_all()[0]
                self.assertEqual(SyncState.FAILED, row.state)
                self.assertEqual("INTERRUPTED_RECOVERED", row.last_error_code)
                self.assertEqual(1, row.attempts)
                self.assertEqual(360, row.next_attempt_at)
                self.assertEqual((), store.recover_interrupted(
                    now=400, stale_after_seconds=120,
                ))
            finally:
                store.close()

    def test_retry_queue_respects_backoff_and_acknowledged_state(self):
        with tempfile.TemporaryDirectory() as root:
            store = SQLiteSyncJournalStore(
                Path(root) / "journal.db", encrypt=test_encrypt, decrypt=test_decrypt
            )
            try:
                self.assertTrue(store.put(sample()))
                self.assertEqual(("batch-00000001",), tuple(
                    e.entry_id for e in store.list_retryable(now=100)
                ))
                self.assertTrue(store.transition(
                    "batch-00000001", expected_states=(SyncState.PENDING,),
                    new_state=SyncState.IN_FLIGHT, now=100,
                ))
                self.assertTrue(store.transition(
                    "batch-00000001", expected_states=(SyncState.IN_FLIGHT,),
                    new_state=SyncState.FAILED, now=101, error_code="NET_TIMEOUT",
                ))
                self.assertEqual((), store.list_retryable(now=160))
                self.assertEqual(("batch-00000001",), tuple(
                    e.entry_id for e in store.list_retryable(now=161)
                ))
            finally:
                store.close()

    def test_requires_explicit_encryption_provider(self):
        with tempfile.TemporaryDirectory() as root:
            with self.assertRaises(ValueError):
                SQLiteSyncJournalStore(Path(root) / "journal.db", encrypt=None, decrypt=test_decrypt)


if __name__ == "__main__":
    unittest.main()
