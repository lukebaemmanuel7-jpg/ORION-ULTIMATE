import base64
import json
import tempfile
import unittest
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

from orion_federation import FederatedDevice, ReplayGuard
from orion_memory import encode_record, make_record
from orion_sync_ecdsa import EcdsaP256SyncSigner, EcdsaP256SyncVerifier, der_signature_to_raw
from orion_sync_encrypted_https_handler import OrionEncryptedSyncHttpsReceiveHandler
from orion_sync_protocol import verify_signed_sync_ack
from orion_sync_replay import SQLiteReplayGuard
from orion_sync_wire_aead import (
    AesGcmSyncWireCipher,
    build_encrypted_signed_sync_message,
    parse_sync_envelope_context,
)


def public(key):
    return key.public_key().public_bytes(
        serialization.Encoding.DER,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )


class Trust:
    def __init__(self, peer, local):
        self.peers = {peer.device_id: peer, local.device_id: local}

    def get_trusted_device_by_id(self, device_id):
        return self.peers.get(device_id)

    def is_trusted(self, device_id, key_id):
        peer = self.peers.get(device_id)
        return peer is not None and peer.signing_key_id == key_id

    def is_authorized(self, device_id, key_id, permission, domain=None):
        return (
            self.is_trusted(device_id, key_id)
            and permission == "sync:write"
            and domain in getattr(self, "allowed_domains", {"KNOWLEDGE"})
        )


class Inbox:
    def __init__(self):
        self.items = []
        self.acks = {}

    def stage(self, raw, **kwargs):
        self.items.append((raw, kwargs))
        return "pending"

    def get_or_create_ack(self, **kwargs):
        key = (
            kwargs["sender_device_id"], kwargs["sender_key_id"],
            kwargs["session_id"], kwargs["sequence"],
        )
        if key not in self.acks:
            self.acks[key] = kwargs["create_ack"]()
        return self.acks[key]


class EncryptedHttpsReceiveTests(unittest.TestCase):
    def setUp(self):
        self.sign_a = ec.generate_private_key(ec.SECP256R1())
        self.sign_b = ec.generate_private_key(ec.SECP256R1())
        self.ecdh_a = ec.generate_private_key(ec.SECP256R1())
        self.ecdh_b = ec.generate_private_key(ec.SECP256R1())
        self.a = FederatedDevice("device-sender-001", "Sender", public(self.sign_a), 2, public(self.ecdh_a))
        self.b = FederatedDevice("device-peer-001", "Receiver", public(self.sign_b), 2, public(self.ecdh_b))
        self.assertTrue(self.a.valid())
        self.assertTrue(self.b.valid())
        self.signer_a = EcdsaP256SyncSigner(
            self.a, lambda msg: der_signature_to_raw(self.sign_a.sign(msg, ec.ECDSA(hashes.SHA256())))
        )
        self.signer_b = EcdsaP256SyncSigner(
            self.b, lambda msg: der_signature_to_raw(self.sign_b.sign(msg, ec.ECDSA(hashes.SHA256())))
        )
        keys = {
            (self.a.device_id, self.b.device_id): b"A" * 32,
            (self.b.device_id, self.a.device_id): b"B" * 32,
        }
        self.cipher = AesGcmSyncWireCipher(
            active_key_version=lambda _peer: 1,
            key_resolver=lambda _peer, _version, sender, recipient: keys[(sender, recipient)],
        )
        self.session = "0123456789abcdef"
        self.sequence = 3
        self.trust = Trust(self.a, self.b)
        self.inbox = Inbox()
        self.temp = tempfile.TemporaryDirectory()
        self.replay_guard = SQLiteReplayGuard(Path(self.temp.name) / "receive-replay.db")
        self.handler = OrionEncryptedSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=self.trust, local_device=self.b,
            signer=self.signer_b, verifier=EcdsaP256SyncVerifier(),
            replay_guard=self.replay_guard, wire_cipher=self.cipher,
        )

    def tearDown(self):
        self.replay_guard.close()
        self.temp.cleanup()

    def _batch_payload(self):
        record = make_record(
            "KNOWLEDGE", "science", "ECDH transport", "Encrypted approval inbox.",
            source="test", tags=("sync",), now_epoch_ms=1000,
        )
        item = {
            "id": record.id,
            "domain": record.domain,
            "fingerprint": record.fingerprint,
            "ormem_base64": base64.b64encode(encode_record(record)).decode("ascii"),
        }
        return json.dumps({
            "format": "ORION-SYNC-BATCH", "version": 1,
            "batch_id": "batch-" + "a" * 32,
            "peer_device_id": self.b.device_id,
            "batch_index": 0,
            "records": [item],
        }, sort_keys=True, separators=(",", ":")).encode()

    def test_encrypted_request_is_verified_staged_and_acknowledged_encrypted(self):
        envelope = build_encrypted_signed_sync_message(
            self._batch_payload(), sender=self.a, recipient_device_id=self.b.device_id,
            session_id=self.session, sequence=self.sequence,
            signer=self.signer_a, cipher=self.cipher,
        )
        context = parse_sync_envelope_context(envelope)
        self.assertEqual(self.a.device_id, context.sender_device_id)
        encrypted_ack = self.handler(envelope)
        self.assertTrue(encrypted_ack.startswith(b"ORION-SYNC-AEAD"))
        self.assertEqual(1, len(self.inbox.items))
        signed_inner, metadata = self.inbox.items[0]
        self.assertTrue(signed_inner.startswith(b"{"))
        self.assertEqual(self.a.device_id, metadata["sender_device_id"])
        self.assertEqual("batch-" + "a" * 32, metadata["batch_id"])

        signed_ack = self.cipher.decrypt(
            encrypted_ack, sender_device_id=self.b.device_id,
            recipient_device_id=self.a.device_id,
            session_id=self.session, sequence=self.sequence,
        )
        verified_ack = verify_signed_sync_ack(
            signed_ack, expected_sender=self.b,
            expected_recipient_device_id=self.a.device_id,
            trust_store=self.trust, verifier=EcdsaP256SyncVerifier(),
            replay_guard=ReplayGuard(),
        )
        self.assertEqual("batch-" + "a" * 32, verified_ack.batch_id)


    def test_exact_retry_returns_the_same_signed_ack_bytes(self):
        envelope = build_encrypted_signed_sync_message(
            self._batch_payload(), sender=self.a, recipient_device_id=self.b.device_id,
            session_id=self.session, sequence=self.sequence,
            signer=self.signer_a, cipher=self.cipher,
        )
        first = self.handler(envelope)
        second = self.handler(envelope)
        first_signed_ack = self.cipher.decrypt(
            first, sender_device_id=self.b.device_id,
            recipient_device_id=self.a.device_id,
            session_id=self.session, sequence=self.sequence,
        )
        second_signed_ack = self.cipher.decrypt(
            second, sender_device_id=self.b.device_id,
            recipient_device_id=self.a.device_id,
            session_id=self.session, sequence=self.sequence,
        )
        self.assertEqual(first_signed_ack, second_signed_ack)
        self.assertEqual(2, len(self.inbox.items))

    def test_domain_without_explicit_consent_is_not_staged(self):
        self.trust.allowed_domains = set()
        envelope = build_encrypted_signed_sync_message(
            self._batch_payload(), sender=self.a, recipient_device_id=self.b.device_id,
            session_id=self.session, sequence=self.sequence,
            signer=self.signer_a, cipher=self.cipher,
        )
        with self.assertRaises(PermissionError):
            self.handler(envelope)
        self.assertEqual([], self.inbox.items)
        # A denied domain must not consume the replay sequence.
        self.trust.allowed_domains = {"KNOWLEDGE"}
        self.assertTrue(self.handler(envelope).startswith(b"ORION-SYNC-AEAD"))
        self.assertEqual(1, len(self.inbox.items))

    def test_tampered_envelope_is_not_staged(self):
        envelope = build_encrypted_signed_sync_message(
            self._batch_payload(), sender=self.a, recipient_device_id=self.b.device_id,
            session_id=self.session, sequence=self.sequence,
            signer=self.signer_a, cipher=self.cipher,
        )
        tampered = envelope[:-1] + bytes((envelope[-1] ^ 1,))
        with self.assertRaises(PermissionError):
            self.handler(tampered)
        self.assertEqual([], self.inbox.items)


if __name__ == "__main__":
    unittest.main()
