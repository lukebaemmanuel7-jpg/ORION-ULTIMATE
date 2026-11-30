import hashlib
import unittest

from orion_federation import FederatedDevice, ReplayGuard
from orion_sync_protocol import build_signed_sync_message
from orion_sync_receiver import OrionSyncReceiveGate
from test_orion_sync_protocol import Trust, sample_payload, signer, verifier


class SyncReceiveGateTests(unittest.TestCase):
    def setUp(self):
        self.sender, self.recipient, payload = sample_payload()
        self.raw = build_signed_sync_message(
            payload, sender=self.sender, recipient_device_id=self.recipient,
            session_id="0123456789abcdef", sequence=0, signer=signer,
        )
        self.staged = []
        self.gate = OrionSyncReceiveGate(
            local_device_id=self.recipient,
            trust_store=Trust(self.sender),
            resolve_peer=lambda device_id, key_id: (
                self.sender if (device_id, key_id) ==
                (self.sender.device_id, self.sender.signing_key_id) else None
            ),
            verifier=verifier,
            replay_guard=ReplayGuard(),
            stage_for_approval=lambda raw, verified: (
                self.staged.append((raw, verified)) or b"signed-ack"
            ),
        )

    def test_verified_message_is_staged_before_ack(self):
        self.assertEqual(self.gate.receive_wire(self.raw), b"signed-ack")
        self.assertEqual(len(self.staged), 1)
        self.assertEqual(self.staged[0][0], self.raw)

    def test_unknown_key_is_rejected_before_staging(self):
        gate = OrionSyncReceiveGate(
            local_device_id=self.recipient, trust_store=Trust(self.sender),
            resolve_peer=lambda *_: None, verifier=verifier,
            replay_guard=ReplayGuard(),
            stage_for_approval=lambda *_: b"signed-ack",
        )
        with self.assertRaises(PermissionError):
            gate.receive_wire(self.raw)
        self.assertEqual(self.staged, [])

    def test_wrong_recipient_and_bad_signature_are_rejected(self):
        wrong = OrionSyncReceiveGate(
            local_device_id="device-another-001", trust_store=Trust(self.sender),
            resolve_peer=lambda *_: self.sender, verifier=verifier,
            replay_guard=ReplayGuard(),
            stage_for_approval=lambda *_: b"signed-ack",
        )
        with self.assertRaises(PermissionError):
            wrong.receive_wire(self.raw)
        bad = OrionSyncReceiveGate(
            local_device_id=self.recipient, trust_store=Trust(self.sender),
            resolve_peer=lambda *_: self.sender, verifier=lambda *_: False,
            replay_guard=ReplayGuard(),
            stage_for_approval=lambda *_: b"signed-ack",
        )
        with self.assertRaises(PermissionError):
            bad.receive_wire(self.raw)

    def test_no_ack_if_durable_staging_fails(self):
        gate = OrionSyncReceiveGate(
            local_device_id=self.recipient, trust_store=Trust(self.sender),
            resolve_peer=lambda *_: self.sender, verifier=verifier,
            replay_guard=ReplayGuard(),
            stage_for_approval=lambda *_: (_ for _ in ()).throw(OSError("disk")),
        )
        with self.assertRaises(OSError):
            gate.receive_wire(self.raw)

    def test_no_ack_if_staging_returns_invalid_receipt(self):
        gate = OrionSyncReceiveGate(
            local_device_id=self.recipient, trust_store=Trust(self.sender),
            resolve_peer=lambda *_: self.sender, verifier=verifier,
            replay_guard=ReplayGuard(),
            stage_for_approval=lambda *_: None,
        )
        with self.assertRaises(RuntimeError):
            gate.receive_wire(self.raw)


if __name__ == "__main__":
    unittest.main()
