import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace

from orion_sync_wire_aead import AesGcmSyncWireCipher
from orion_sync_replay import SQLiteReplayGuard
from orion_sync_delivery import OrionSyncDeliveryCoordinator


class FakeRuntime:
    def __init__(self, *, ack_ok=True, send_error=False):
        self.calls = []
        self.ack_ok = ack_ok
        self.send_error = send_error

    def mark_sync_batch_in_flight(self, entry_id, *, now):
        self.calls.append(("in_flight", entry_id, now))
        return True

    def build_sync_wire_message(self, entry_id, **kwargs):
        self.calls.append(("build", entry_id, kwargs["session_id"], kwargs["sequence"]))
        return b"signed-wire"

    def send_sync_wire_https(self, endpoint, wire, **kwargs):
        self.calls.append(("send", endpoint, wire))
        if self.send_error:
            raise OSError("secret response details")
        return b"signed-ack"

    def accept_sync_ack(self, entry_id, ack, **kwargs):
        self.calls.append(("ack", entry_id, kwargs["expected_session_id"], kwargs["expected_sequence"]))
        return self.ack_ok

    def mark_sync_batch_failed(self, entry_id, *, error_code, now):
        self.calls.append(("failed", entry_id, error_code, now))
        return True


class DeliveryCoordinatorTests(unittest.TestCase):
    def setUp(self):
        self.runtime = FakeRuntime()
        self.coordinator = OrionSyncDeliveryCoordinator(self.runtime)
        self.kwargs = dict(
            endpoint="https://peer.example/v1/sync", ssl_context=object(),
            sender_device=object(), expected_peer=type("Peer", (), {"device_id": "device-peer-001"})(),
            local_device_id="device-local-001", session_id="0123456789abcdef",
            sequence=7, signer=lambda _: b"x" * 64, verifier=lambda *_: True,
            ack_replay_guard=object(), now=100, timeout=10,
        )

    def test_exact_ack_confirms_batch(self):
        result = self.coordinator.deliver_one("batch-" + "a" * 32, **self.kwargs)
        self.assertEqual("ACKNOWLEDGED", result.status)
        self.assertTrue(result.acknowledgement_verified)
        self.assertEqual(("ack", "batch-" + "a" * 32, "0123456789abcdef", 7), self.runtime.calls[-1])

    def test_ack_mismatch_marks_failed(self):
        self.runtime.ack_ok = False
        result = self.coordinator.deliver_one("batch-" + "a" * 32, **self.kwargs)
        self.assertEqual("FAILED", result.status)
        self.assertEqual("ACK_MISMATCH", self.runtime.calls[-1][2])

    def test_transport_failure_is_retriable_and_does_not_ack(self):
        self.runtime.send_error = True
        result = self.coordinator.deliver_one("batch-" + "a" * 32, **self.kwargs)
        self.assertEqual("FAILED", result.status)
        self.assertEqual("DELIVERY_ERROR", result.detail_code)
        self.assertFalse(any(call[0] == "ack" for call in self.runtime.calls))

    def test_v2_delivery_encrypts_request_and_decrypts_encrypted_ack(self):
        local_id = "device-local-001"
        peer_id = "device-peer-001"
        keys = {
            (local_id, peer_id): b"A" * 32,
            (peer_id, local_id): b"B" * 32,
        }
        cipher = AesGcmSyncWireCipher(
            active_key_version=lambda _peer: 1,
            key_resolver=lambda _peer, _version, sender, recipient: keys[(sender, recipient)],
        )

        class EncryptedRuntime(FakeRuntime):
            def send_sync_wire_https(self, endpoint, wire, **kwargs):
                self.calls.append(("send", endpoint, wire))
                return cipher.encrypt(
                    b"signed-ack", sender_device_id=peer_id,
                    recipient_device_id=local_id,
                    session_id="0123456789abcdef", sequence=7,
                )

        runtime = EncryptedRuntime()
        coordinator = OrionSyncDeliveryCoordinator(runtime)
        args = dict(self.kwargs)
        with tempfile.TemporaryDirectory() as root:
            guard = SQLiteReplayGuard(Path(root) / "ack-replay.db")
            try:
                args.update(
                    sender_device=SimpleNamespace(device_id=local_id, protocol_version=2),
                    expected_peer=SimpleNamespace(device_id=peer_id, protocol_version=2),
                    wire_cipher=cipher, ack_replay_guard=guard,
                )
                result = coordinator.deliver_one("batch-" + "a" * 32, **args)
                self.assertEqual("ACKNOWLEDGED", result.status)
                sent = next(call[2] for call in runtime.calls if call[0] == "send")
                self.assertTrue(sent.startswith(b"ORION-SYNC-AEAD"))
                self.assertTrue(any(call[0] == "ack" for call in runtime.calls))
            finally:
                guard.close()

    def test_invalid_endpoint_is_rejected_before_state_transition(self):
        args = dict(self.kwargs)
        args["endpoint"] = "http://peer.example/v1/sync"
        with self.assertRaises(ValueError):
            self.coordinator.deliver_one("batch-" + "a" * 32, **args)
        self.assertEqual([], self.runtime.calls)


if __name__ == "__main__":
    unittest.main()
