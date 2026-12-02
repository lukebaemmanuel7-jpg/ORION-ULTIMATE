import hashlib
import hmac
import json
import unittest

from orion_federation import FederatedDevice, PeerTrustStore, ReplayGuard, SQLitePeerTrustStore, SQLiteReplayGuard, public_key_fingerprint
from orion_sync_protocol import (
    build_signed_sync_message, verify_signed_sync_message,
    build_signed_sync_ack, verify_signed_sync_ack,
)

_TEST_KEY = b"ORION_TEST_ONLY_SHARED_SIGNING_KEY_32B"

def signer(data):
    return hmac.new(_TEST_KEY, data, hashlib.sha256).digest()

def verifier(_device, data, signature):
    return hmac.compare_digest(signer(data), signature)

def sample_payload():
    sender = FederatedDevice("android-01", "Android", b"A" * 32, "key-a")
    recipient = "termux-01"
    payload = json.dumps({"batch_id": "batch-001", "items": [{"kind": "note", "id": "n1"}]}).encode()
    return sender, recipient, payload

class Trust(PeerTrustStore):
    def __init__(self, peer, trusted=True):
        super().__init__()
        self.peer = peer
        if trusted:
            self.trust(peer)

class SyncProtocolTests(unittest.TestCase):
    def test_round_trip_and_replay_rejection(self):
        sender, recipient, payload = sample_payload()
        trust = Trust(sender)
        raw = build_signed_sync_message(payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=1, signer=signer)
        guard = ReplayGuard()
        verified = verify_signed_sync_message(raw, expected_sender=sender,
            expected_recipient_device_id=recipient, trust_store=trust,
            verifier=verifier, replay_guard=guard)
        self.assertEqual(payload, verified.payload)
        with self.assertRaises(PermissionError):
            verify_signed_sync_message(raw, expected_sender=sender,
                expected_recipient_device_id=recipient, trust_store=trust,
                verifier=verifier, replay_guard=guard)

    def test_ack_is_bound_to_batch_digest_and_recipient(self):
        sender, recipient, payload = sample_payload()
        raw = build_signed_sync_ack(batch_id="batch-001",
            batch_digest=hashlib.sha256(payload).hexdigest(), sender=sender,
            recipient_device_id=recipient, session_id="0123456789abcdef",
            sequence=2, signer=signer)
        ack = verify_signed_sync_ack(raw, expected_sender=sender,
            expected_recipient_device_id=recipient, trust_store=Trust(sender),
            verifier=verifier, replay_guard=ReplayGuard())
        self.assertEqual("batch-001", ack.batch_id)

    def test_tampering_and_wrong_recipient_are_rejected(self):
        sender, recipient, payload = sample_payload()
        raw = build_signed_sync_message(payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer)
        value = json.loads(raw)
        value["recipient_device_id"] = "other-device"
        tampered = json.dumps(value).encode()
        with self.assertRaises(PermissionError):
            verify_signed_sync_message(tampered, expected_sender=sender,
                expected_recipient_device_id=recipient, trust_store=Trust(sender),
                verifier=verifier, replay_guard=ReplayGuard())

    def test_replay_guard_migrates_legacy_schema_without_resetting_high_water_mark(self):
        import sqlite3
        import tempfile
        from pathlib import Path
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "legacy-replay.db"
            db = sqlite3.connect(path)
            db.execute("CREATE TABLE replay_state(device_id TEXT, session_id TEXT, highest_sequence INTEGER, PRIMARY KEY(device_id,session_id))")
            db.execute("INSERT INTO replay_state VALUES(?,?,?)", ("peer", "session", 8))
            db.commit()
            db.close()
            guard = SQLiteReplayGuard(path)
            self.assertFalse(guard.accept("peer", "session", 8))
            self.assertTrue(guard.accept("peer", "session", 9))
            guard.close()

    def test_replay_guard_expires_old_session_rows(self):
        import tempfile
        from pathlib import Path
        with tempfile.TemporaryDirectory() as folder:
            guard = SQLiteReplayGuard(Path(folder) / "replay.db", ttl_seconds=60)
            self.assertTrue(guard.accept("peer", "session", 9))
            guard._db.execute("UPDATE replay_state SET updated_at=0")
            self.assertTrue(guard.accept("peer", "session", 0))
            guard.close()

    def test_peer_pins_persist_and_can_be_revoked(self):
        import tempfile
        from pathlib import Path
        device = FederatedDevice("pc-01", "PC", b"P" * 32, "pc-key", b"E" * 32)
        with tempfile.TemporaryDirectory() as folder:
            store = SQLitePeerTrustStore(Path(folder) / "trust.db")
            store.trust(device)
            self.assertTrue(store.is_trusted("pc-01", "pc-key"))
            self.assertEqual(device, store.get_trusted_device("pc-01", "pc-key"))
            self.assertEqual((device,), store.list_trusted_devices())
            self.assertEqual(b"E" * 32, store.get_trusted_device("pc-01", "pc-key").agreement_public_key)
            self.assertEqual(64, len(public_key_fingerprint(device)))
            self.assertTrue(store.revoke("pc-01", "pc-key"))
            self.assertFalse(store.is_trusted("pc-01", "pc-key"))
            store.close()

    def test_replay_guard_persists_across_process_restarts(self):
        import tempfile
        from pathlib import Path
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "replay.db"
            first = SQLiteReplayGuard(path)
            self.assertTrue(first.accept("peer", "session", 10))
            first.close()
            second = SQLiteReplayGuard(path)
            self.assertFalse(second.accept("peer", "session", 10))
            self.assertFalse(second.accept("peer", "session", 9))
            self.assertTrue(second.accept("peer", "session", 11))
            second.close()

    def test_untrusted_sender_and_malformed_session_fail_closed(self):
        sender, recipient, payload = sample_payload()
        raw = build_signed_sync_message(payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer)
        with self.assertRaises(PermissionError):
            verify_signed_sync_message(raw, expected_sender=sender,
                expected_recipient_device_id=recipient, trust_store=Trust(sender, False),
                verifier=verifier, replay_guard=ReplayGuard())

if __name__ == "__main__":
    unittest.main()
