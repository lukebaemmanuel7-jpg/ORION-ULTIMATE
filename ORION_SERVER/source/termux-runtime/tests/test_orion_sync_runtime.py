import hashlib
import ssl
import hmac
import tempfile
import unittest
from pathlib import Path
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec

from orion_federation import FederatedDevice
from orion_sync_runtime import OrionSyncTrustRuntime
from orion_sync_replay import SQLiteReplayGuard
from orion_sync_wire_aead import AesGcmSyncWireCipher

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

    def enroll(self, permissions=("sync:read", "sync:write"), domains=()):
        challenge = self.runtime.registry.create_enrollment_challenge(
            self.peer.device_id, permissions=permissions, allowed_domains=domains
        )
        payload = challenge.signed_payload()
        self.runtime.registry.enroll(
            self.peer,
            challenge_id=challenge.challenge_id,
            proof_of_possession=sign(DEVICE, payload),
            administrator_approval=sign(ADMIN, payload),
            permissions=permissions,
            allowed_domains=domains,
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

    def test_runtime_composes_v2_identity_durable_replay_and_mtls_server(self):
        signing_peer = ec.generate_private_key(ec.SECP256R1())
        ecdh_peer = ec.generate_private_key(ec.SECP256R1())
        signing_local = ec.generate_private_key(ec.SECP256R1())
        ecdh_local = ec.generate_private_key(ec.SECP256R1())
        def public(key):
            return key.public_key().public_bytes(
                serialization.Encoding.DER,
                serialization.PublicFormat.SubjectPublicKeyInfo,
            )
        peer = FederatedDevice(
            "peer-runtime-v2", "Peer v2", public(signing_peer), 2, public(ecdh_peer)
        )
        local = FederatedDevice(
            "local-runtime-v2", "Local v2", public(signing_local), 2, public(ecdh_local)
        )
        challenge = self.runtime.registry.create_enrollment_challenge(peer.device_id)
        payload = challenge.signed_payload()
        self.runtime.registry.enroll(
            peer, challenge_id=challenge.challenge_id,
            proof_of_possession=sign(DEVICE, payload),
            administrator_approval=sign(ADMIN, payload),
            permissions=("sync:read", "sync:write"),
            expected_registry_version=challenge.registry_version,
        )
        self.assertEqual(peer, self.runtime.trust_store.get_trusted_device_by_id(peer.device_id))

        replay = SQLiteReplayGuard(Path(self.temp.name) / "network-replay.db")
        try:
            cipher = AesGcmSyncWireCipher(
                active_key_version=lambda _peer: 1,
                key_resolver=lambda *_args: b"K" * 32,
            )
            tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            tls.verify_mode = ssl.CERT_REQUIRED
            tls.minimum_version = ssl.TLSVersion.TLSv1_2
            class Inbox:
                def stage(self, *_args, **_kwargs):
                    return None
                def get_or_create_ack(self, *, create_ack, **_kwargs):
                    return create_ack()
            server = self.runtime.create_encrypted_https_server(
                host="127.0.0.1", port=0, ssl_context=tls,
                inbox=Inbox(), local_device=local,
                signer=lambda _message: b"s" * 64,
                verifier=lambda *_args: True,
                replay_guard=replay, wire_cipher=cipher,
            )
            self.assertEqual("OrionSyncHttpsServer", type(server).__name__)
            server.close()
        finally:
            replay.close()

    def test_runtime_enforces_domain_scoped_sync_authorization(self):
        self.enroll(domains=("KNOWLEDGE",))
        self.assertTrue(self.runtime.trust_store.is_authorized(
            self.peer.device_id, self.peer.signing_key_id,
            "sync:write", "KNOWLEDGE"
        ))
        self.assertFalse(self.runtime.trust_store.is_authorized(
            self.peer.device_id, self.peer.signing_key_id,
            "sync:write", "DOCUMENT"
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
