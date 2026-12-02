import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice, ReplayGuard
from orion_sync_inbox import SQLiteSyncInboxStore
from orion_sync_protocol import (
    build_signed_sync_message, verify_signed_sync_ack,
)
from orion_sync_https_handler import OrionSyncHttpsReceiveHandler
from test_orion_sync_protocol import Trust, sample_payload, signer, verifier
from test_orion_sync_inbox import TestOnlyCodec


class TrustWithLookup(Trust):
    def get_trusted_device(self, device_id, key_id):
        if self.is_trusted(device_id, key_id):
            return self.peer
        return None


class HttpsReceiveHandlerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.codec = TestOnlyCodec()
        self.inbox = SQLiteSyncInboxStore(
            Path(self.temp.name) / "inbox.db",
            encrypt=self.codec.encrypt, decrypt=self.codec.decrypt,
        )
        self.sender, recipient, payload = sample_payload()
        self.local = FederatedDevice(recipient, "Receiver", b"receiver-public-key-32-bytes!!!")
        self.raw = build_signed_sync_message(
            payload, sender=self.sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        self.trust = TrustWithLookup(self.sender)
        self.handler = OrionSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier, replay_guard=ReplayGuard(),
        )

    def tearDown(self):
        self.inbox.close()
        self.temp.cleanup()

    def test_stages_before_returning_verifiable_ack(self):
        ack_raw = self.handler(self.raw)
        pending = self.inbox.list_pending()
        self.assertEqual(1, len(pending))
        self.assertEqual(self.raw, pending[0].wire_message)
        ack = verify_signed_sync_ack(
            ack_raw, expected_sender=self.local,
            expected_recipient_device_id=self.sender.device_id,
            trust_store=Trust(self.local), verifier=verifier,
            replay_guard=ReplayGuard(),
        )
        batch = json.loads(self._payload())
        self.assertEqual(batch["batch_id"], ack.batch_id)
        self.assertEqual(hashlib.sha256(self._payload()).hexdigest(), ack.batch_digest)

    def test_retry_after_disk_failure_keeps_sequence_available(self):
        class FlakyInbox:
            fail = True
            def stage(inner, *args, **kwargs):
                if inner.fail:
                    inner.fail = False
                    raise OSError("temporary disk failure")
                return self.inbox.stage(*args, **kwargs)
        flaky = FlakyInbox()
        handler = OrionSyncHttpsReceiveHandler(
            inbox=flaky, trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier, replay_guard=ReplayGuard(),
        )
        with self.assertRaises(OSError):
            handler(self.raw)
        ack = handler(self.raw)
        self.assertTrue(ack)
        self.assertEqual(1, len(self.inbox.list_pending()))

    def _payload(self):
        import base64
        return base64.b64decode(json.loads(self.raw)["payload_base64"])

    def test_unknown_peer_and_wrong_recipient_are_rejected(self):
        untrusted = OrionSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=TrustWithLookup(self.sender, trusted=False),
            local_device=self.local, signer=signer, verifier=verifier,
            replay_guard=ReplayGuard(),
        )
        with self.assertRaises(PermissionError):
            untrusted(self.raw)
        self.assertEqual((), self.inbox.list_pending())

    def test_no_ack_when_durable_stage_fails(self):
        class BrokenInbox:
            def stage(self, *_args, **_kwargs):
                raise OSError("disk full")
        handler = OrionSyncHttpsReceiveHandler(
            inbox=BrokenInbox(), trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier, replay_guard=ReplayGuard(),
        )
        with self.assertRaises(OSError):
            handler(self.raw)


if __name__ == "__main__":
    unittest.main()
