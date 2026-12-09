import tempfile
import unittest
from pathlib import Path

from orion_sync_aead import AesGcmSyncCipher
from orion_sync_inbox import SQLiteSyncInboxStore


class SyncInboxTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        # Use the real AES-256-GCM adapter for the at-rest confidentiality test.
        # The previous TestOnlyCodec appended plaintext to its test envelope,
        # making the database assertion fail by design rather than testing
        # the production encryption contract.
        self.keys = {1: b"1" * 32}
        self.codec = AesGcmSyncCipher(
            active_key_version=lambda: 1,
            key_resolver=lambda version: self.keys[version],
        )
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


    def test_signed_ack_cache_is_encrypted_stable_and_survives_reopen(self):
        args = dict(
            sender_device_id="device-sender-01",
            sender_key_id="a" * 64,
            session_id="session-000000001",
            sequence=7,
            batch_id="batch-" + "a" * 32,
            batch_digest="b" * 64,
        )
        calls = []
        first = self.store.get_or_create_ack(
            **args, create_ack=lambda: (calls.append(1) or b"signed-ack-original")
        )
        self.assertEqual(b"signed-ack-original", first)
        self.assertEqual(1, len(calls))
        database_bytes = self.path.read_bytes()
        self.assertNotIn(b"signed-ack-original", database_bytes)

        self.store.close()
        self.store = SQLiteSyncInboxStore(
            self.path, encrypt=self.codec.encrypt, decrypt=self.codec.decrypt,
            capacity=2,
        )
        second = self.store.get_or_create_ack(
            **args, create_ack=lambda: (calls.append(2) or b"different-new-signature")
        )
        self.assertEqual(first, second)
        self.assertEqual(1, len(calls))

    def test_ack_cache_rejects_sequence_reuse_for_another_batch(self):
        args = dict(
            sender_device_id="device-sender-01",
            sender_key_id="c" * 64,
            session_id="session-000000002",
            sequence=3,
            batch_id="batch-" + "c" * 32,
            batch_digest="d" * 64,
        )
        self.store.get_or_create_ack(**args, create_ack=lambda: b"first-ack")
        with self.assertRaises(ValueError):
            self.store.get_or_create_ack(
                **{**args, "batch_id": "batch-" + "e" * 32, "batch_digest": "f" * 64},
                create_ack=lambda: b"second-ack",
            )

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

    def test_keep_local_resolution_is_explicit_atomic_and_audited(self):
        pending_id = self.store.stage(
            b"conflicting-signed-wire", sender_device_id="device-sender-01",
            sender_key_id="9" * 64,
        )
        with self.assertRaises(PermissionError):
            self.store.resolve_conflict_keep_local(
                pending_id, explicitly_confirmed=False, resolved_at=500,
            )
        self.assertEqual(1, len(self.store.list_pending()))

        self.assertTrue(self.store.resolve_conflict_keep_local(
            pending_id, explicitly_confirmed=True, resolved_at=501,
        ))
        self.assertEqual((), self.store.list_pending())
        self.assertEqual(
            {"action": "KEEP_LOCAL", "resolved_at": 501},
            self.store.get_conflict_resolution(pending_id),
        )
        # Idempotent terminal behavior: a second decision cannot rewrite audit.
        self.assertFalse(self.store.resolve_conflict_keep_local(
            pending_id, explicitly_confirmed=True, resolved_at=999,
        ))
        self.assertEqual(
            {"action": "KEEP_LOCAL", "resolved_at": 501},
            self.store.get_conflict_resolution(pending_id),
        )

    def test_keep_local_unknown_pending_fails_without_audit(self):
        with self.assertRaises(KeyError):
            self.store.resolve_conflict_keep_local(
                "a" * 64, explicitly_confirmed=True, resolved_at=500,
            )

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

    def test_semantic_batch_deduplicates_across_wire_sessions(self):
        args = dict(
            sender_device_id="device-sender-01", sender_key_id="e" * 64,
            batch_id="batch-" + "1" * 32, batch_digest="f" * 64,
        )
        first = self.store.stage(b"wire-session-one", **args)
        second = self.store.stage(b"wire-session-two", **args)
        self.assertEqual(first, second)
        self.assertEqual(1, len(self.store.list_pending()))

    def test_semantic_batch_digest_conflict_fails_closed(self):
        args = dict(
            sender_device_id="device-sender-01", sender_key_id="f" * 64,
            batch_id="batch-" + "2" * 32, batch_digest="a" * 64,
        )
        self.store.stage(b"wire-original", **args)
        with self.assertRaises(ValueError):
            self.store.stage(
                b"wire-conflicting",
                **{**args, "batch_digest": "b" * 64},
            )
        self.assertEqual(1, len(self.store.list_pending()))

    def test_applied_semantic_batch_is_not_reopened(self):
        args = dict(
            sender_device_id="device-sender-01", sender_key_id="1" * 64,
            batch_id="batch-" + "3" * 32, batch_digest="c" * 64,
        )
        first = self.store.stage(b"wire-before-apply", **args)
        self.assertTrue(self.store.mark(first, state="APPLIED", explicitly_approved=True))
        duplicate = self.store.stage(b"wire-after-apply-new-session", **args)
        self.assertEqual(first, duplicate)
        self.assertEqual((), self.store.list_pending())


if __name__ == "__main__":
    unittest.main()
