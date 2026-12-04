import base64
import hashlib
import hmac
import json
import time
import unittest

from orion_federation import FederatedDevice, PeerTrustStore, ReplayGuard
from orion_sync_protocol import (
    build_signed_sync_message, build_signed_sync_ack,
    verify_signed_sync_message, verify_signed_sync_ack,
)

_TEST_KEY = b"test-only-hmac-key-for-unit-tests"


def signer(message: bytes) -> bytes:
    return hmac.new(_TEST_KEY, message, hashlib.sha256).digest()


def verifier(_device, message: bytes, signature: bytes) -> bool:
    return hmac.compare_digest(signer(message), signature)


def sample_payload():
    sender = FederatedDevice("sender-device", "Sender", b"sender-public-key-123456")
    recipient_id = "receiver-device"
    payload = json.dumps({"batch_id": "batch-001", "items": []}).encode()
    return sender, recipient_id, payload


class Trust(PeerTrustStore):
    def __init__(self, peer, trusted=True):
        super().__init__()
        self.peer = peer
        if trusted:
            self.trust(peer)

    def is_trusted(self, device_id, key_id):
        return super().is_trusted(device_id, key_id)


class SignedSyncProtocolTests(unittest.TestCase):
    def setUp(self):
        self.sender, self.recipient, self.payload = sample_payload()
        self.trust = Trust(self.sender)

    def test_signed_message_verifies_and_replay_is_rejected(self):
        raw = build_signed_sync_message(
            self.payload, sender=self.sender, recipient_device_id=self.recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        guard = ReplayGuard()
        verified = verify_signed_sync_message(
            raw, expected_sender=self.sender,
            expected_recipient_device_id=self.recipient,
            trust_store=self.trust, verifier=verifier, replay_guard=guard,
        )
        self.assertEqual(self.payload, verified.payload)
        with self.assertRaises(PermissionError):
            verify_signed_sync_message(
                raw, expected_sender=self.sender,
                expected_recipient_device_id=self.recipient,
                trust_store=self.trust, verifier=verifier, replay_guard=guard,
            )

    def test_tampered_message_and_wrong_recipient_are_rejected(self):
        raw = build_signed_sync_message(
            self.payload, sender=self.sender, recipient_device_id=self.recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        value = json.loads(raw)
        value["recipient_device_id"] = "other-device"
        tampered = json.dumps(value).encode()
        with self.assertRaises(PermissionError):
            verify_signed_sync_message(
                tampered, expected_sender=self.sender,
                expected_recipient_device_id=self.recipient,
                trust_store=self.trust, verifier=verifier, replay_guard=ReplayGuard(),
            )

    def test_untrusted_device_is_rejected(self):
        raw = build_signed_sync_message(
            self.payload, sender=self.sender, recipient_device_id=self.recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        with self.assertRaises(PermissionError):
            verify_signed_sync_message(
                raw, expected_sender=self.sender,
                expected_recipient_device_id=self.recipient,
                trust_store=Trust(self.sender, trusted=False),
                verifier=verifier, replay_guard=ReplayGuard(),
            )

    def test_replay_guard_rejects_invalid_duplicate_and_out_of_order_sequences(self):
        guard = ReplayGuard()
        session = "0123456789abcdef"
        self.assertFalse(guard.accept("", session, 0))
        self.assertFalse(guard.accept("peer", "short", 0))
        self.assertFalse(guard.accept("peer", session, True))
        self.assertTrue(guard.accept("peer", session, 2))
        self.assertFalse(guard.accept("peer", session, 1))
        self.assertFalse(guard.accept("peer", session, 2))
        self.assertTrue(guard.accept("peer", session, 3))

    def test_malformed_signed_ack_does_not_consume_replay_sequence(self):
        receiver = FederatedDevice(self.recipient, "Receiver", b"receiver-public-key-123456")
        trust = Trust(receiver)
        guard = ReplayGuard()
        envelope = {
            "version": 1,
            "kind": "ack",
            "sender_device_id": receiver.device_id,
            "sender_key_id": receiver.signing_key_id,
            "recipient_device_id": self.sender.device_id,
            "session_id": "0123456789abcdef",
            "sequence": 7,
            "issued_at": int(time.time()),
            "batch_id": "batch-001",
            "batch_digest": "not-a-valid-digest",
        }
        canonical = json.dumps(envelope, ensure_ascii=False, sort_keys=True,
                               separators=(",", ":"), allow_nan=False).encode()
        envelope["signature_base64"] = base64.b64encode(signer(canonical)).decode("ascii")
        malformed = json.dumps(envelope, sort_keys=True, separators=(",", ":")).encode()
        with self.assertRaises(ValueError):
            verify_signed_sync_ack(
                malformed, expected_sender=receiver,
                expected_recipient_device_id=self.sender.device_id,
                trust_store=trust, verifier=verifier, replay_guard=guard,
            )

        valid = build_signed_sync_ack(
            batch_id="batch-001", batch_digest=hashlib.sha256(self.payload).hexdigest(),
            sender=receiver, recipient_device_id=self.sender.device_id,
            session_id="0123456789abcdef", sequence=7, signer=signer,
        )
        accepted = verify_signed_sync_ack(
            valid, expected_sender=receiver,
            expected_recipient_device_id=self.sender.device_id,
            trust_store=trust, verifier=verifier, replay_guard=guard,
        )
        self.assertEqual(7, accepted.sequence)

    def test_signed_ack_verifies(self):
        receiver = FederatedDevice(self.recipient, "Receiver", b"receiver-public-key-123456")
        ack = build_signed_sync_ack(
            batch_id="batch-001", batch_digest=hashlib.sha256(self.payload).hexdigest(),
            sender=receiver, recipient_device_id=self.sender.device_id,
            session_id="0123456789abcdef", sequence=1, signer=signer,
        )
        verified = verify_signed_sync_ack(
            ack, expected_sender=receiver,
            expected_recipient_device_id=self.sender.device_id,
            trust_store=Trust(receiver), verifier=verifier, replay_guard=ReplayGuard(),
        )
        self.assertEqual("batch-001", verified.batch_id)


if __name__ == "__main__":
    unittest.main()
