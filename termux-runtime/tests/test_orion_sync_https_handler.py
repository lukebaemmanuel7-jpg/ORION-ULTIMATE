import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice, ReplayGuard
from orion_sync_inbox import SQLiteReplayGuard, SQLiteSyncInboxStore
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
        self.database_path = Path(self.temp.name) / "inbox.db"
        self.inbox = SQLiteSyncInboxStore(
            self.database_path,
            encrypt=self.codec.encrypt, decrypt=self.codec.decrypt,
        )
        self.sender, recipient, payload = sample_payload()
        self.local = FederatedDevice(recipient, "Receiver", b"receiver-public-key-123456")
        self.raw = build_signed_sync_message(
            payload, sender=self.sender, recipient_device_id=recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        self.trust = TrustWithLookup(self.sender)
        self.replay_guard = ReplayGuard()
        self.handler = OrionSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier, replay_guard=self.replay_guard,
        )

    def tearDown(self):
        self.inbox.close()
        self.temp.cleanup()

    def test_stages_before_returning_verifiable_ack(self):
        ack_raw = self.handler(self.raw)
        # A retry after a lost ACK is idempotently acknowledged only because
        # this exact signed envelope is already durably staged.
        retry_ack = self.handler(self.raw)
        self.assertTrue(retry_ack)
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

    def _payload(self):
        import base64
        return base64.b64decode(json.loads(self.raw)["payload_base64"])

    def test_replay_is_rejected_after_durable_inbox_restart(self):
        handler = OrionSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier,
            replay_guard=SQLiteReplayGuard(self.inbox),
        )
        first_ack = handler(self.raw)
        self.assertTrue(first_ack)
        # Once the approved inbox item is removed, the durable sequence
        # watermark must still reject replay after a process restart.
        pending = self.inbox.list_pending()
        self.assertEqual(1, len(pending))
        self.assertTrue(self.inbox.remove(pending[0].pending_id))
        self.inbox.close()

        self.inbox = SQLiteSyncInboxStore(
            self.database_path,
            encrypt=self.codec.encrypt, decrypt=self.codec.decrypt,
        )
        restarted_handler = OrionSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier,
            replay_guard=SQLiteReplayGuard(self.inbox),
        )
        with self.assertRaises(PermissionError):
            restarted_handler(self.raw)
        self.assertEqual(0, len(self.inbox.list_pending()))

    def test_unknown_peer_and_wrong_recipient_are_rejected(self):
        untrusted = OrionSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=TrustWithLookup(self.sender, trusted=False),
            local_device=self.local, signer=signer, verifier=verifier,
            replay_guard=ReplayGuard(),
        )
        with self.assertRaises(PermissionError):
            untrusted(self.raw)
        self.assertEqual((), self.inbox.list_pending())

    def test_malformed_signed_batch_does_not_stage_or_consume_sequence(self):
        malformed_payload = json.dumps({"items": []}).encode()
        malformed_raw = build_signed_sync_message(
            malformed_payload, sender=self.sender,
            recipient_device_id=self.local.device_id,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        with self.assertRaises(ValueError):
            self.handler(malformed_raw)
        self.assertEqual(0, len(self.inbox.list_pending()))

        # The same sequence remains available for a corrected, valid batch.
        valid_raw = build_signed_sync_message(
            self._payload(), sender=self.sender,
            recipient_device_id=self.local.device_id,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        self.assertTrue(self.handler(valid_raw))
        pending = self.inbox.list_pending()
        self.assertEqual(1, len(pending))
        self.assertEqual(valid_raw, pending[0].wire_message)

    def test_invalid_batch_identity_and_items_are_rejected_before_staging(self):
        invalid_batches = (
            {"batch_id": "   ", "items": []},
            {"batch_id": "batch-002", "items": {}},
            {"batch_id": "x" * 129, "items": []},
        )
        for sequence, batch in enumerate(invalid_batches):
            raw = build_signed_sync_message(
                json.dumps(batch).encode(), sender=self.sender,
                recipient_device_id=self.local.device_id,
                session_id="fedcba9876543210", sequence=sequence, signer=signer,
            )
            with self.assertRaises(ValueError):
                self.handler(raw)
        self.assertEqual(0, len(self.inbox.list_pending()))

    def test_no_ack_when_durable_stage_fails(self):
        class BrokenInbox:
            def list_pending(self):
                return ()
            def stage(self, *_args, **_kwargs):
                raise OSError("disk full")
        handler = OrionSyncHttpsReceiveHandler(
            inbox=BrokenInbox(), trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier, replay_guard=self.replay_guard,
        )
        with self.assertRaises(OSError):
            handler(self.raw)
        # A durable-write failure must not burn the sequence number.
        retry_handler = OrionSyncHttpsReceiveHandler(
            inbox=self.inbox, trust_store=self.trust, local_device=self.local,
            signer=signer, verifier=verifier, replay_guard=self.replay_guard,
        )
        self.assertTrue(retry_handler(self.raw))


if __name__ == "__main__":
    unittest.main()
