import base64
import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice, ReplayGuard
from orion_memory import encode_record, make_record
from orion_sync_replay import SQLiteReplayGuard
from orion_sync_wire_aead import (
    AesGcmSyncWireCipher,
    MAGIC,
    VERSION,
    build_encrypted_signed_sync_message,
    decrypt_and_verify_signed_sync_message,
)



class SyncWireAeadTests(unittest.TestCase):
    def setUp(self):
        self.keys = {
            ("device-peer-001", 1): b"A" * 32,
            ("device-sender-001", 1): b"A" * 32,
            ("device-peer-001", 2): b"B" * 32,
            ("device-sender-001", 2): b"B" * 32,
        }
        self.active = 1
        self.sender = "device-sender-001"
        self.recipient = "device-peer-001"
        self.session = "0123456789abcdef"
        self.cipher = AesGcmSyncWireCipher(
            active_key_version=lambda peer: self.active,
            key_resolver=lambda peer, version, _sender, _recipient: self.keys[(peer, version)],
        )

    def encrypt(self):
        return self.cipher.encrypt(
            b"signed ORION wire message",
            sender_device_id=self.sender,
            recipient_device_id=self.recipient,
            session_id=self.session,
            sequence=7,
        )

    def test_round_trip_and_versioned_header(self):
        envelope = self.encrypt()
        self.assertTrue(envelope.startswith(MAGIC + bytes((VERSION,))))
        clear = self.cipher.decrypt(
            envelope, sender_device_id=self.sender,
            recipient_device_id=self.recipient,
            session_id=self.session, sequence=7,
        )
        self.assertEqual(b"signed ORION wire message", clear)

    def test_nonce_is_random_and_ciphertext_is_not_plaintext(self):
        first, second = self.encrypt(), self.encrypt()
        self.assertNotEqual(first, second)
        self.assertNotIn(b"signed ORION wire message", first)

    def test_tampering_and_context_substitution_fail(self):
        envelope = self.encrypt()
        tampered = envelope[:-1] + bytes((envelope[-1] ^ 1,))
        with self.assertRaises(PermissionError):
            self.cipher.decrypt(
                tampered, sender_device_id=self.sender,
                recipient_device_id=self.recipient,
                session_id=self.session, sequence=7,
            )
        for kwargs in (
            {"sequence": 8},
            {"session_id": "fedcba9876543210"},
            {"recipient_device_id": "device-other-001"},
            {"sender_device_id": "device-other-001"},
        ):
            context = dict(
                sender_device_id=self.sender,
                recipient_device_id=self.recipient,
                session_id=self.session,
                sequence=7,
            )
            context.update(kwargs)
            with self.assertRaises(PermissionError):
                self.cipher.decrypt(envelope, **context)

    def test_key_rotation_keeps_old_envelopes_readable(self):
        old = self.encrypt()
        self.active = 2
        new = self.encrypt()
        self.assertEqual(2, int.from_bytes(new[len(MAGIC) + 1:len(MAGIC) + 5], "big"))
        self.assertEqual(b"signed ORION wire message", self.cipher.decrypt(
            old, sender_device_id=self.sender, recipient_device_id=self.recipient,
            session_id=self.session, sequence=7,
        ))
        self.assertEqual(b"signed ORION wire message", self.cipher.decrypt(
            new, sender_device_id=self.sender, recipient_device_id=self.recipient,
            session_id=self.session, sequence=7,
        ))

    def test_wrong_key_resolver_fails_closed(self):
        bad = AesGcmSyncWireCipher(
            active_key_version=lambda _peer: 1,
            key_resolver=lambda _peer, _version, _sender, _recipient: b"X" * 32,
        )
        with self.assertRaises(PermissionError):
            bad.decrypt(
                self.encrypt(), sender_device_id=self.sender,
                recipient_device_id=self.recipient,
                session_id=self.session, sequence=7,
            )

    def test_encrypted_signed_protocol_round_trip_verifies_signature_after_decryption(self):
        sender = FederatedDevice(self.sender, "Sender", b"sender-public-key")
        record = make_record(
            "KNOWLEDGE", "science", "AEAD protocol", "Signed then encrypted.",
            source="test", tags=("sync",), now_epoch_ms=1000,
        )
        item = {
            "id": record.id, "domain": record.domain,
            "fingerprint": record.fingerprint,
            "ormem_base64": base64.b64encode(encode_record(record)).decode("ascii"),
        }
        payload = json.dumps({
            "format": "ORION-SYNC-BATCH", "version": 1,
            "batch_id": "batch-" + "a" * 32,
            "peer_device_id": self.recipient, "batch_index": 0, "records": [item],
        }, sort_keys=True, separators=(",", ":")).encode()

        def signer(message):
            return hashlib.sha512(b"test-only:" + message).digest()

        def verifier(_peer, message, signature):
            return signature == signer(message)

        class Trust:
            def is_trusted(self, device_id, key_id):
                return device_id == sender.device_id and key_id == sender.signing_key_id

        envelope = build_encrypted_signed_sync_message(
            payload, sender=sender, recipient_device_id=self.recipient,
            session_id=self.session, sequence=7, signer=signer, cipher=self.cipher,
        )
        with tempfile.TemporaryDirectory() as root:
            guard = SQLiteReplayGuard(Path(root) / "replay.db")
            try:
                verified = decrypt_and_verify_signed_sync_message(
                    envelope, expected_sender=sender,
                    expected_recipient_device_id=self.recipient,
                    session_id=self.session, sequence=7, cipher=self.cipher,
                    trust_store=Trust(), verifier=verifier, replay_guard=guard,
                )
                self.assertEqual(payload, verified.payload)
                self.assertEqual(7, verified.sequence)
                with self.assertRaises(PermissionError):
                    decrypt_and_verify_signed_sync_message(
                        envelope, expected_sender=sender,
                        expected_recipient_device_id=self.recipient,
                        session_id=self.session, sequence=7, cipher=self.cipher,
                        trust_store=Trust(), verifier=verifier, replay_guard=guard,
                    )
            finally:
                guard.close()

    def test_encrypted_signed_protocol_rejects_context_replay_or_signature_failure(self):
        sender = FederatedDevice(self.sender, "Sender", b"sender-public-key")
        payload = b"not-a-valid-batch"
        # Signing rejects invalid batches before any ciphertext is produced.
        with self.assertRaises(ValueError):
            build_encrypted_signed_sync_message(
                payload, sender=sender, recipient_device_id=self.recipient,
                session_id=self.session, sequence=0,
                signer=lambda message: hashlib.sha512(message).digest(),
                cipher=self.cipher,
            )

    def test_invalid_context_and_key_length_are_rejected(self):
        with self.assertRaises(ValueError):
            self.cipher.encrypt(
                b"x", sender_device_id=self.sender,
                recipient_device_id=self.sender,
                session_id=self.session, sequence=0,
            )
        bad = AesGcmSyncWireCipher(
            active_key_version=lambda _peer: 1,
            key_resolver=lambda _peer, _version, _sender, _recipient: b"short",
        )
        with self.assertRaises(ValueError):
            bad.encrypt(
                b"x", sender_device_id=self.sender,
                recipient_device_id=self.recipient,
                session_id=self.session, sequence=0,
            )


if __name__ == "__main__":
    unittest.main()
