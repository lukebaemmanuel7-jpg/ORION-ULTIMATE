import hashlib
import hmac
import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice
from orion_sync_runtime import OrionSyncTrustRuntime

INTEGRITY = b"runtime-registry-integrity-key-32bytes"
ADMIN = b"runtime-admin-test-key"
DEVICE = b"runtime-device-test-key"


def sign(key, payload):
    return hmac.new(key, payload, hashlib.sha256).digest()


class SyncRuntimeTrustIntegrationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.db = Path(self.temp.name) / "trust.db"
        self.runtime = self.make_runtime()
        self.peer = FederatedDevice("peer-runtime", "Termux peer", b"runtime-peer-public-key-material")
        self.local = FederatedDevice("local-runtime", "Local ORION", b"runtime-local-public-key-material")

    def make_runtime(self, key=INTEGRITY):
        return OrionSyncTrustRuntime(
            self.db,
            integrity_key_provider=lambda: key,
            verify_device_proof=lambda _device, payload, proof:
                hmac.compare_digest(sign(DEVICE, payload), proof),
            verify_admin_approval=lambda payload, approval:
                hmac.compare_digest(sign(ADMIN, payload), approval),
        )

    def enroll(self, permissions=("sync:read", "sync:write")):
        challenge = self.runtime.registry.create_enrollment_challenge(self.peer.device_id)
        payload = challenge.signed_payload()
        self.runtime.registry.enroll(
            self.peer,
            challenge_id=challenge.challenge_id,
            proof_of_possession=sign(DEVICE, payload),
            administrator_approval=sign(ADMIN, payload),
            permissions=permissions,
            expected_registry_version=challenge.registry_version,
        )

    def tearDown(self):
        self.runtime.close()
        self.temp.cleanup()

    def test_runtime_verifies_registry_at_startup_and_enforces_write_permission(self):
        self.enroll(("sync:read",))
        self.assertTrue(self.runtime.registry.verify_integrity())
        self.assertIsNone(self.runtime.trust_store.get_trusted_device(
            self.peer.device_id, self.peer.signing_key_id
        ))
        self.assertTrue(self.runtime.trust_store.is_trusted(
            self.peer.device_id, self.peer.signing_key_id
        ))

    def test_registry_device_with_write_permission_is_resolved(self):
        self.enroll()
        self.assertEqual(self.peer, self.runtime.trust_store.get_trusted_device(
            self.peer.device_id, self.peer.signing_key_id
        ))

    def test_startup_fails_closed_when_registry_key_is_wrong(self):
        self.enroll()
        self.runtime.close()
        with self.assertRaises(RuntimeError):
            self.make_runtime(b"different-integrity-key-which-is-32bytes")

    def test_runtime_rejects_corrupted_registry_before_handler_creation(self):
        self.enroll()
        self.runtime.registry._db.execute(
            "UPDATE trusted_devices SET name='tampered' WHERE device_id=?",
            (self.peer.device_id,),
        )
        with self.assertRaises(RuntimeError):
            self.runtime.create_receive_handler(
                inbox=object(),
                local_device=self.local,
                signer=lambda payload: payload,
                verifier=lambda *_: True,
                replay_guard=object(),
            )


if __name__ == "__main__":
    unittest.main()
