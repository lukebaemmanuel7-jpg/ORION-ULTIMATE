import base64
import hashlib
import json
import unittest

from orion_federation import FederatedDevice, ReplayGuard
from orion_memory import encode_record, make_record
from orion_sync_protocol import (
    build_signed_sync_message, verify_signed_sync_message,
    build_signed_sync_ack, verify_signed_sync_ack, validate_batch_payload,
    _decode_canonical_base64,
)
from orion_sync_replay import SQLiteReplayGuard


class Trust:
    def __init__(self, peer, trusted=True):
        self.peer = peer
        self.trusted = trusted
    def is_trusted(self, device_id, key_id):
        return self.trusted and device_id == self.peer.device_id and key_id == self.peer.signing_key_id


def signer(message):
    # Deterministic test double only; production must inject Ed25519/Keystore.
    return hashlib.sha512(b"test-only:" + message).digest()


def verifier(peer, message, signature):
    return signature == signer(message)


def sample_payload():
    sender = FederatedDevice("device-sender-001", "Sender", b"sender-public")
    recipient = "device-target-001"
    record = make_record(
        "KNOWLEDGE", "web_research", "Protocol test", "Bounded payload test.",
        source="https://example.invalid/", tags=("test",), now_epoch_ms=1000,
    )
    item = {
        "id": record.id,
        "domain": record.domain,
        "fingerprint": record.fingerprint,
        "ormem_base64": base64.b64encode(encode_record(record)).decode("ascii"),
    }
    envelope = {
        "format": "ORION-SYNC-BATCH",
        "version": 1,
        "batch_id": "batch-" + "a" * 32,
        "peer_device_id": recipient,
        "batch_index": 0,
        "records": [item],
    }
    payload = json.dumps(envelope, ensure_ascii=False, sort_keys=True,
                         separators=(",", ":")).encode("utf-8")
    return sender, recipient, payload


class SyncProtocolTests(unittest.TestCase):
    def test_signed_message_verifies_and_sequence_is_enforced(self):
        sender, recipient, payload = sample_payload()
        raw = build_signed_sync_message(
            payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        guard = ReplayGuard()
        verified = verify_signed_sync_message(
            raw, expected_sender=sender, expected_recipient_device_id=recipient,
            trust_store=Trust(sender), verifier=verifier, replay_guard=guard,
        )
        self.assertEqual(payload, verified.payload)
        with self.assertRaises(PermissionError):
            verify_signed_sync_message(
                raw, expected_sender=sender, expected_recipient_device_id=recipient,
                trust_store=Trust(sender), verifier=verifier, replay_guard=guard,
            )

    def test_exact_wire_retransmission_can_be_verified_again_after_lost_ack(self):
        import tempfile
        from pathlib import Path

        sender, recipient, payload = sample_payload()
        raw = build_signed_sync_message(
            payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        changed = json.loads(payload)
        changed["batch_index"] = 1
        changed_payload = json.dumps(
            changed, ensure_ascii=False, sort_keys=True, separators=(",", ":")
        ).encode("utf-8")
        different_wire = build_signed_sync_message(
            changed_payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        with tempfile.TemporaryDirectory() as root:
            guard = SQLiteReplayGuard(Path(root) / "replay.db")
            try:
                kwargs = dict(
                    expected_sender=sender,
                    expected_recipient_device_id=recipient,
                    trust_store=Trust(sender), verifier=verifier,
                    replay_guard=guard,
                )
                self.assertEqual(
                    payload, verify_signed_sync_message(raw, **kwargs).payload
                )
                # A retry of the exact signed wire is safe and lets the receiver
                # reproduce its durable ACK when the previous ACK was lost.
                self.assertEqual(
                    payload, verify_signed_sync_message(raw, **kwargs).payload
                )
                # A different valid signed message cannot reuse that sequence.
                with self.assertRaises(PermissionError):
                    verify_signed_sync_message(different_wire, **kwargs)
            finally:
                guard.close()

    def test_untrusted_peer_and_invalid_signature_fail_closed(self):
        sender, recipient, payload = sample_payload()
        raw = build_signed_sync_message(
            payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        with self.assertRaises(PermissionError):
            verify_signed_sync_message(
                raw, expected_sender=sender, expected_recipient_device_id=recipient,
                trust_store=Trust(sender, trusted=False), verifier=verifier,
                replay_guard=ReplayGuard(),
            )
        with self.assertRaises(PermissionError):
            verify_signed_sync_message(
                raw, expected_sender=sender, expected_recipient_device_id=recipient,
                trust_store=Trust(sender), verifier=lambda *_: False,
                replay_guard=ReplayGuard(),
            )

    def test_tampered_payload_and_wrong_recipient_are_rejected(self):
        sender, recipient, payload = sample_payload()
        raw = build_signed_sync_message(
            payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        data = json.loads(raw)
        data["payload_base64"] = base64.b64encode(payload + b"x").decode("ascii")
        tampered = json.dumps(data, sort_keys=True, separators=(",", ":")).encode()
        with self.assertRaises(ValueError):
            verify_signed_sync_message(
                tampered, expected_sender=sender, expected_recipient_device_id=recipient,
                trust_store=Trust(sender), verifier=verifier, replay_guard=ReplayGuard(),
            )
        with self.assertRaises(ValueError):
            build_signed_sync_message(
                payload, sender=sender, recipient_device_id="device-other-001",
                session_id="0123456789abcdef", sequence=0, signer=signer,
            )


    def test_signed_ack_is_bound_to_exact_batch_and_replay_guard(self):
        sender, recipient, _payload = sample_payload()
        receiver = FederatedDevice(recipient, "Receiver", b"receiver-public")
        batch_id = "batch-" + "a" * 32
        digest = "b" * 64
        raw = build_signed_sync_ack(
            batch_id=batch_id, batch_digest=digest, sender=receiver,
            recipient_device_id=sender.device_id,
            session_id="fedcba9876543210", sequence=0, signer=signer,
        )
        guard = ReplayGuard()
        ack = verify_signed_sync_ack(
            raw, expected_sender=receiver,
            expected_recipient_device_id=sender.device_id,
            trust_store=Trust(receiver), verifier=verifier, replay_guard=guard,
        )
        self.assertEqual(batch_id, ack.batch_id)
        self.assertEqual(digest, ack.batch_digest)
        with self.assertRaises(PermissionError):
            verify_signed_sync_ack(
                raw, expected_sender=receiver,
                expected_recipient_device_id=sender.device_id,
                trust_store=Trust(receiver), verifier=verifier, replay_guard=guard,
            )

    def test_mismatched_signed_ack_does_not_consume_expected_replay_sequence(self):
        sender, recipient, _payload = sample_payload()
        receiver = FederatedDevice(recipient, "Receiver", b"receiver-public")
        expected_id = "batch-" + "a" * 32
        expected_digest = "b" * 64
        session = "fedcba9876543210"
        wrong = build_signed_sync_ack(
            batch_id="batch-" + "c" * 32, batch_digest=expected_digest,
            sender=receiver, recipient_device_id=sender.device_id,
            session_id=session, sequence=0, signer=signer,
        )
        correct = build_signed_sync_ack(
            batch_id=expected_id, batch_digest=expected_digest,
            sender=receiver, recipient_device_id=sender.device_id,
            session_id=session, sequence=0, signer=signer,
        )
        guard = ReplayGuard()
        common = dict(
            expected_sender=receiver,
            expected_recipient_device_id=sender.device_id,
            trust_store=Trust(receiver), verifier=verifier,
            replay_guard=guard, expected_batch_id=expected_id,
            expected_batch_digest=expected_digest,
            expected_session_id=session, expected_sequence=0,
        )
        with self.assertRaises(PermissionError):
            verify_signed_sync_ack(wrong, **common)
        accepted = verify_signed_sync_ack(correct, **common)
        self.assertEqual(expected_id, accepted.batch_id)

    def test_batch_json_requires_canonical_encoding_and_integer_version(self):
        sender, recipient, payload = sample_payload()
        self.assertTrue(validate_batch_payload(payload, recipient))
        self.assertFalse(validate_batch_payload(payload + b" ", recipient))
        data = json.loads(payload)
        data["version"] = True  # bool is an int subclass in Python; wire schema forbids it.
        boolean_version = json.dumps(
            data, ensure_ascii=False, sort_keys=True, separators=(",", ":")
        ).encode("utf-8")
        self.assertFalse(validate_batch_payload(boolean_version, recipient))

    def test_base64_decoder_rejects_noncanonical_pad_bits(self):
        # "AA==" and "AB==" can decode to the same byte with permissive decoders.
        self.assertEqual(b"\x00", _decode_canonical_base64("AA=="))
        with self.assertRaises(ValueError):
            _decode_canonical_base64("AB==")

    def test_wire_version_must_be_json_integer_not_boolean(self):
        sender, recipient, payload = sample_payload()
        raw = build_signed_sync_message(
            payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        data = json.loads(raw)
        data["version"] = True
        malformed = json.dumps(data, ensure_ascii=False, sort_keys=True,
                               separators=(",", ":")).encode("utf-8")
        with self.assertRaises(ValueError):
            verify_signed_sync_message(
                malformed, expected_sender=sender,
                expected_recipient_device_id=recipient, trust_store=Trust(sender),
                verifier=verifier, replay_guard=ReplayGuard(),
            )

    def test_ack_version_must_be_json_integer_not_boolean(self):
        sender, recipient, _payload = sample_payload()
        receiver = FederatedDevice(recipient, "Receiver", b"receiver-public")
        raw = build_signed_sync_ack(
            batch_id="batch-" + "a" * 32, batch_digest="b" * 64,
            sender=receiver, recipient_device_id=sender.device_id,
            session_id="fedcba9876543210", sequence=0, signer=signer,
        )
        data = json.loads(raw)
        data["version"] = True
        malformed = json.dumps(data, ensure_ascii=False, sort_keys=True,
                               separators=(",", ":")).encode("utf-8")
        with self.assertRaises(ValueError):
            verify_signed_sync_ack(
                malformed, expected_sender=receiver,
                expected_recipient_device_id=sender.device_id,
                trust_store=Trust(receiver), verifier=verifier,
                replay_guard=ReplayGuard(),
            )

    def test_personal_domain_is_rejected_in_wire_payload(self):
        sender, recipient, payload = sample_payload()
        data = json.loads(payload)
        data["records"][0]["domain"] = "PERSONAL"
        bad_payload = json.dumps(data, sort_keys=True, separators=(",", ":")).encode()
        with self.assertRaises(ValueError):
            build_signed_sync_message(
                bad_payload, sender=sender, recipient_device_id=recipient,
                session_id="0123456789abcdef", sequence=0, signer=signer,
            )

    def test_noncanonical_and_duplicate_json_keys_are_rejected(self):
        sender, recipient, payload = sample_payload()
        raw = build_signed_sync_message(
            payload, sender=sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        with self.assertRaises(ValueError):
            verify_signed_sync_message(
                raw + b" ", expected_sender=sender, expected_recipient_device_id=recipient,
                trust_store=Trust(sender), verifier=verifier, replay_guard=ReplayGuard(),
            )
        duplicate = b'{"format":"ORION-SYNC-WIRE","format":"ORION-SYNC-WIRE"}'
        with self.assertRaises(ValueError):
            verify_signed_sync_message(
                duplicate, expected_sender=sender, expected_recipient_device_id=recipient,
                trust_store=Trust(sender), verifier=verifier, replay_guard=ReplayGuard(),
            )


if __name__ == "__main__":
    unittest.main()
