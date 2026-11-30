import base64
import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice, JsonPeerTrustStore, ReplayGuard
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


class HttpsReceiveHandlerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        root = Path(self.temp.name)
        self.sender = FederatedDevice("device-sender-001", "Sender", b"sender-public")
        self.local = FederatedDevice("device-local-001", "Local", b"local-public")
        self.trust = JsonPeerTrustStore(root / "data")
        self.assertTrue(self.trust.pin(self.sender))
        cipher = AesGcmSyncCipher(
            active_key_version=lambda: 1,
            key_resolver=lambda version: b"k" * 32 if version == 1 else None,
        )
        self.inbox = SQLiteSyncInboxStore(
            root / "inbox.db", encrypt=cipher.encrypt, decrypt=cipher.decrypt,
        )
        self.handler = OrionSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier, replay_guard=ReplayGuard(),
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

    def test_duplicate_replay_is_rejected(self):
        self.handler(self.wire)
        with self.assertRaises(PermissionError):
            self.handler(self.wire)
        self.assertEqual(1, len(self.inbox.list_pending()))


if __name__ == "__main__":
    unittest.main()
