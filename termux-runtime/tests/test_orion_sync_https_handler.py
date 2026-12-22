import base64
import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice, JsonPeerTrustStore, ReplayGuard
from orion_sync_replay import SQLiteReplayGuard
from orion_memory import encode_record, make_record
from orion_sync_aead import AesGcmSyncCipher
from orion_sync_https_handler import OrionSyncHttpsReceiveHandler
from orion_sync_inbox import SQLiteSyncInboxStore
from orion_sync_protocol import (
    build_signed_sync_message, verify_signed_sync_ack,
)


class TestKeyring:
    active_key_version = 1
    def resolve_key(self, version):
        return b"k" * 32 if version == 1 else None


def signer(data):
    return hashlib.sha512(b"test-only:" + data).digest()


def verifier(peer, data, signature):
    return signature == signer(data)


class ScopedJsonTrustStore:
    def __init__(self, store):
        self.store = store
        self.allowed_domains = {"KNOWLEDGE"}

    def pin(self, device):
        return self.store.pin(device)

    def revoke(self, device_id, explicitly_approved=False):
        return self.store.revoke(device_id, explicitly_approved=explicitly_approved)

    def get_trusted_device(self, device_id, key_id):
        return self.store.get_trusted_device(device_id, key_id)

    def is_trusted(self, device_id, key_id):
        return self.store.is_trusted(device_id, key_id)

    def is_authorized(self, device_id, key_id, permission, domain=None):
        return self.is_trusted(device_id, key_id) and permission == "sync:write" and domain in self.allowed_domains


class HttpsReceiveHandlerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        root = Path(self.temp.name)
        self.sender = FederatedDevice("device-sender-001", "Sender", b"sender-public")
        self.local = FederatedDevice("device-local-001", "Local", b"local-public")
        self.trust_store = JsonPeerTrustStore(root / "data")
        self.assertTrue(self.trust_store.pin(self.sender))
        self.trust = ScopedJsonTrustStore(self.trust_store)
        cipher = AesGcmSyncCipher(
            active_key_version=lambda: 1,
            key_resolver=lambda version: b"k" * 32 if version == 1 else None,
        )
        self.inbox = SQLiteSyncInboxStore(
            root / "inbox.db", encrypt=cipher.encrypt, decrypt=cipher.decrypt,
        )
        self.handler = OrionSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier,
            replay_guard=SQLiteReplayGuard(root / "replay.db"),
        )
        record = make_record(
            "KNOWLEDGE", "sync-test", "Receive handler", "Staged only.",
            source="https://example.invalid/", tags=("test",), now_epoch_ms=1000,
        )
        item = {
            "id": record.id, "domain": record.domain,
            "fingerprint": record.fingerprint,
            "ormem_base64": base64.b64encode(encode_record(record)).decode("ascii"),
        }
        payload = json.dumps({
            "format": "ORION-SYNC-BATCH", "version": 1,
            "batch_id": "batch-" + "a" * 32,
            "peer_device_id": self.local.device_id, "batch_index": 0,
            "records": [item],
        }, sort_keys=True, separators=(",", ":")).encode()
        self.wire = build_signed_sync_message(
            payload, sender=self.sender, recipient_device_id=self.local.device_id,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )

    def tearDown(self):
        self.inbox.close()
        self.handler.replay_guard.close()
        self.temp.cleanup()

    def test_persists_before_returning_bound_signed_ack(self):
        ack_raw = self.handler(self.wire)
        ack = verify_signed_sync_ack(
            ack_raw, expected_sender=self.local,
            expected_recipient_device_id=self.sender.device_id,
            trust_store=type("Trust", (), {
                "is_trusted": lambda _self, device_id, key_id:
                    device_id == self.local.device_id and key_id == self.local.signing_key_id
            })(),
            verifier=verifier, replay_guard=ReplayGuard(),
        )
        self.assertEqual("batch-" + "a" * 32, ack.batch_id)
        self.assertEqual(1, len(self.inbox.list_pending()))

    def test_untrusted_or_tampered_message_gets_no_ack(self):
        self.trust.revoke(self.sender.device_id, explicitly_approved=True)
        with self.assertRaises(PermissionError):
            self.handler(self.wire)
        self.assertEqual((), self.inbox.list_pending())

    def test_domain_consent_is_checked_before_replay_or_staging(self):
        self.trust.allowed_domains.clear()
        with self.assertRaises(PermissionError):
            self.handler(self.wire)
        self.assertEqual((), self.inbox.list_pending())
        self.trust.allowed_domains.add("KNOWLEDGE")
        self.assertTrue(self.handler(self.wire))
        self.assertEqual(1, len(self.inbox.list_pending()))

    def test_exact_retransmission_reuses_durable_ack_without_duplicate_staging(self):
        first_ack = self.handler(self.wire)
        retransmitted_ack = self.handler(self.wire)
        self.assertEqual(first_ack, retransmitted_ack)
        self.assertEqual(1, len(self.inbox.list_pending()))


    def test_new_session_retransmission_reuses_approval_and_gets_fresh_ack(self):
        second_wire = build_signed_sync_message(
            self._payload_from_wire(),
            sender=self.sender, recipient_device_id=self.local.device_id,
            session_id="fedcba9876543210", sequence=1, signer=signer,
        )
        first_ack = self.handler(self.wire)
        second_ack = self.handler(second_wire)
        self.assertNotEqual(first_ack, second_ack)
        ack = json.loads(second_ack.decode("utf-8"))
        self.assertEqual("fedcba9876543210", ack["session_id"])
        self.assertEqual(1, ack["sequence"])
        self.assertEqual(1, len(self.inbox.list_pending()))

    def _payload_from_wire(self):
        return base64.b64decode(json.loads(self.wire.decode("utf-8"))["payload_base64"])

if __name__ == "__main__":
    unittest.main()
