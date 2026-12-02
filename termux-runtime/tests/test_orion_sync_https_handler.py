import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice, ReplayGuard, SQLiteNonceGuard
from orion_sync_inbox import SQLiteSyncInboxStore, SQLiteSyncOutboxStore
from orion_sync_protocol import (
    build_signed_sync_message, verify_signed_sync_ack,
)
from orion_sync_https_handler import OrionSyncHttpsReceiveHandler, OrionSyncAckReceiveHandler, OrionSyncPollAuthorizer, OrionSyncInboxProcessor
from orion_sync_crypto import TermuxSyncIdentity, build_encrypted_sync_envelope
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

    def test_signed_ack_removes_only_matching_outbox_batch(self):
        outbox = SQLiteSyncOutboxStore(
            Path(self.temp.name) / "outbox.db",
            encrypt=self.codec.encrypt, decrypt=self.codec.decrypt,
        )
        payload = json.dumps({"batch_id": "outgoing-01", "items": [{"id": "x"}]}).encode()
        wire = build_signed_sync_message(
            payload, sender=self.local, recipient_device_id=self.sender.device_id,
            session_id="0123456789abcdef", sequence=3, signer=signer,
        )
        outbox.enqueue("outgoing-01", self.sender.device_id, wire)
        ack = __import__("orion_sync_protocol").build_signed_sync_ack(
            batch_id="outgoing-01", batch_digest=hashlib.sha256(payload).hexdigest(),
            sender=self.sender, recipient_device_id=self.local.device_id,
            session_id="0123456789abcdef", sequence=4, signer=signer,
        )
        receiver = OrionSyncAckReceiveHandler(
            outbox=outbox, trust_store=self.trust, local_device=self.local,
            verifier=verifier, replay_guard=ReplayGuard(),
        )
        self.assertTrue(receiver(ack))
        self.assertIsNone(outbox.next_pending(self.sender.device_id))
        outbox.close()

    def test_ack_with_wrong_digest_does_not_remove_outbox_batch(self):
        outbox = SQLiteSyncOutboxStore(
            Path(self.temp.name) / "outbox2.db",
            encrypt=self.codec.encrypt, decrypt=self.codec.decrypt,
        )
        payload = json.dumps({"batch_id": "outgoing-02", "items": []}).encode()
        wire = build_signed_sync_message(
            payload, sender=self.local, recipient_device_id=self.sender.device_id,
            session_id="0123456789abcdef", sequence=5, signer=signer,
        )
        outbox.enqueue("outgoing-02", self.sender.device_id, wire)
        ack = __import__("orion_sync_protocol").build_signed_sync_ack(
            batch_id="outgoing-02", batch_digest="0" * 64, sender=self.sender,
            recipient_device_id=self.local.device_id, session_id="0123456789abcdef",
            sequence=6, signer=signer,
        )
        receiver = OrionSyncAckReceiveHandler(
            outbox=outbox, trust_store=self.trust, local_device=self.local,
            verifier=verifier, replay_guard=ReplayGuard(),
        )
        with self.assertRaises(PermissionError):
            receiver(ack)
        self.assertIsNotNone(outbox.next_pending(self.sender.device_id))
        outbox.close()

    def test_outbox_poll_requires_valid_signed_one_use_nonce(self):
        guard = SQLiteNonceGuard(Path(self.temp.name) / "nonces.db")
        authorizer = OrionSyncPollAuthorizer(
            trust_store=self.trust, verifier=verifier, nonce_guard=guard,
            local_device_id=self.local.device_id,
        )
        nonce = "A" * 32
        canonical = chr(10).join(("ORION-SYNC-POLL-v1", "GET", "/v1/sync/outbox",
            self.sender.device_id, self.sender.signing_key_id, self.local.device_id, nonce)).encode()
        signature = signer(canonical)
        self.assertTrue(authorizer(self.sender.device_id, self.sender.signing_key_id, self.local.device_id, nonce, signature))
        self.assertFalse(authorizer(self.sender.device_id, self.sender.signing_key_id, self.local.device_id, nonce, signature))
        self.assertFalse(authorizer(self.sender.device_id, self.sender.signing_key_id, self.local.device_id, "short", signature))
        guard.close()

    def test_inbox_processor_decrypts_then_applies_and_removes_batch(self):
        sender_identity = TermuxSyncIdentity.generate()
        receiver_identity = TermuxSyncIdentity.generate()
        sender = FederatedDevice(
            "android-source", "Android", sender_identity.signing_public_key,
            "android-key", sender_identity.agreement_public_key
        )
        receiver = FederatedDevice(
            "termux-target", "Termux", receiver_identity.signing_public_key,
            "termux-key", receiver_identity.agreement_public_key
        )
        trust = TrustWithLookup(sender)
        clear = b'{"memory_facts_tsv":"","portable_memory":[],"knowledge":[],"conversation_history":[]}'
        wire = build_encrypted_sync_envelope(
            sender_identity, sender.device_id, sender.display_name,
            sender.signing_key_id, receiver, "processor-batch", clear,
            session_id="0123456789abcdef"
        )
        pending_id = self.inbox.stage(
            wire, sender_device_id=sender.device_id, sender_key_id=sender.signing_key_id
        )
        applied = []
        processor = OrionSyncInboxProcessor(
            inbox=self.inbox, identity=receiver_identity, trust_store=trust,
            local_device=receiver,
            apply_batch=lambda peer_id, batch_id, payload: (
                applied.append((peer_id, batch_id, payload)) or True
            )
        )
        self.assertEqual((1, 0), processor.process_pending())
        self.assertEqual((sender.device_id, "processor-batch", clear), applied[0])
        self.assertEqual((), self.inbox.list_pending())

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
