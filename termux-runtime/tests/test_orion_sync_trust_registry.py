import hashlib
import hmac
import json
import sqlite3
import tempfile
import unittest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from pathlib import Path

from orion_federation import FederatedDevice
from orion_trust_registry import OrionAuthenticatedTrustRegistry

_TEST_KEY = b"test-only-registry-integrity-key-32-bytes"
_ADMIN_KEY = b"test-only-admin-approval-key"
_DEVICE_KEY = b"test-only-device-proof-key"


def signature(key: bytes, payload: bytes) -> bytes:
    return hmac.new(key, payload, hashlib.sha256).digest()


class AuthenticatedTrustRegistryTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.path = Path(self.temp.name) / "trust.db"
        self.registry = self.make_registry()
        self.device = FederatedDevice("termux-node-01", "Termux", b"device-public-key-material-00001")

    def make_registry(self):
        return OrionAuthenticatedTrustRegistry(
            self.path,
            integrity_key_provider=lambda: _TEST_KEY,
            verify_device_proof=lambda device, payload, proof:
                hmac.compare_digest(signature(_DEVICE_KEY, payload), proof),
            verify_admin_approval=lambda payload, approval:
                hmac.compare_digest(signature(_ADMIN_KEY, payload), approval),
        )

    def enroll(self, *, ttl=3600, now=1_800_000_000):
        challenge = self.registry.create_enrollment_challenge(
            self.device.device_id, authorization_ttl_seconds=ttl, now_seconds=now
        )
        payload = challenge.signed_payload()
        return self.registry.enroll(
            self.device,
            challenge_id=challenge.challenge_id,
            proof_of_possession=signature(_DEVICE_KEY, payload),
            administrator_approval=signature(_ADMIN_KEY, payload),
            permissions=("sync:read", "sync:write"),
            authorization_ttl_seconds=ttl,
            expected_registry_version=challenge.registry_version,
            now_seconds=now,
        )

    def tearDown(self):
        self.registry.close()
        self.temp.cleanup()

    def test_enrollment_requires_admin_approval_and_proof_of_possession(self):
        challenge = self.registry.create_enrollment_challenge(self.device.device_id, now_seconds=100)
        payload = challenge.signed_payload()
        with self.assertRaises(PermissionError):
            self.registry.enroll(
                self.device, challenge_id=challenge.challenge_id,
                proof_of_possession=signature(_DEVICE_KEY, payload),
                administrator_approval=b"forged",
                expected_registry_version=0, now_seconds=100,
            )
        self.assertFalse(self.registry.is_trusted(self.device.device_id, self.device.signing_key_id))

        challenge = self.registry.create_enrollment_challenge(self.device.device_id, now_seconds=100)
        payload = challenge.signed_payload()
        record = self.registry.enroll(
            self.device, challenge_id=challenge.challenge_id,
            proof_of_possession=signature(_DEVICE_KEY, payload),
            administrator_approval=signature(_ADMIN_KEY, payload),
            expected_registry_version=0, now_seconds=100,
        )
        self.assertEqual("trusted", record.state)
        self.assertTrue(self.registry.authorize(
            self.device.device_id, self.device.signing_key_id, "sync:write", now_seconds=101
        ))

    def test_admin_approval_binds_permissions_domains_and_expiry(self):
        requested = ("sync:read", "sync:write")
        domains = ("KNOWLEDGE",)
        ttl = 3600
        challenge = self.registry.create_enrollment_challenge(
            self.device.device_id, permissions=requested,
            allowed_domains=domains, authorization_ttl_seconds=ttl,
            now_seconds=1_800_000_000,
        )
        payload = challenge.signed_payload()
        with self.assertRaises(PermissionError):
            self.registry.enroll(
                self.device, challenge_id=challenge.challenge_id,
                proof_of_possession=signature(_DEVICE_KEY, payload),
                administrator_approval=signature(_ADMIN_KEY, payload),
                permissions=requested, allowed_domains=("DOCUMENT",),
                authorization_ttl_seconds=ttl,
                expected_registry_version=challenge.registry_version,
                now_seconds=1_800_000_000,
            )

        challenge = self.registry.create_enrollment_challenge(
            self.device.device_id, permissions=requested,
            allowed_domains=domains, authorization_ttl_seconds=ttl,
            now_seconds=1_800_000_000,
        )
        payload = challenge.signed_payload()
        record = self.registry.enroll(
            self.device, challenge_id=challenge.challenge_id,
            proof_of_possession=signature(_DEVICE_KEY, payload),
            administrator_approval=signature(_ADMIN_KEY, payload),
            permissions=requested, allowed_domains=domains,
            authorization_ttl_seconds=ttl,
            expected_registry_version=challenge.registry_version,
            now_seconds=1_800_000_000,
        )
        self.assertEqual(("KNOWLEDGE",), record.allowed_domains)
        self.assertTrue(self.registry.authorize(
            self.device.device_id, self.device.signing_key_id,
            "sync:write", domain="KNOWLEDGE", now_seconds=1_800_000_001,
        ))
        self.assertFalse(self.registry.authorize(
            self.device.device_id, self.device.signing_key_id,
            "sync:write", domain="DOCUMENT", now_seconds=1_800_000_001,
        ))


    def test_read_only_domain_scoped_consent_is_valid(self):
        challenge = self.registry.create_enrollment_challenge(
            self.device.device_id,
            permissions=("sync:read",),
            allowed_domains=("KNOWLEDGE",),
            authorization_ttl_seconds=3600,
            now_seconds=1_800_000_000,
        )
        payload = challenge.signed_payload()
        record = self.registry.enroll(
            self.device,
            challenge_id=challenge.challenge_id,
            proof_of_possession=signature(_DEVICE_KEY, payload),
            administrator_approval=signature(_ADMIN_KEY, payload),
            permissions=("sync:read",),
            allowed_domains=("KNOWLEDGE",),
            authorization_ttl_seconds=3600,
            expected_registry_version=challenge.registry_version,
            now_seconds=1_800_000_000,
        )
        self.assertEqual(("sync:read",), record.permissions)
        self.assertTrue(self.registry.authorize(
            self.device.device_id, self.device.signing_key_id,
            "sync:read", domain="KNOWLEDGE", now_seconds=1_800_000_001,
        ))
        self.assertFalse(self.registry.authorize(
            self.device.device_id, self.device.signing_key_id,
            "sync:write", domain="KNOWLEDGE", now_seconds=1_800_000_001,
        ))

    def test_invalid_device_proof_is_rejected(self):
        challenge = self.registry.create_enrollment_challenge(self.device.device_id, now_seconds=100)
        payload = challenge.signed_payload()
        with self.assertRaises(PermissionError):
            self.registry.enroll(
                self.device, challenge_id=challenge.challenge_id,
                proof_of_possession=b"not-a-proof",
                administrator_approval=signature(_ADMIN_KEY, payload),
                expected_registry_version=0, now_seconds=100,
            )

    def test_challenge_is_single_use_and_expires(self):
        challenge = self.registry.create_enrollment_challenge(self.device.device_id, now_seconds=100)
        payload = challenge.signed_payload()
        with self.assertRaises(PermissionError):
            self.registry.enroll(
                self.device, challenge_id=challenge.challenge_id,
                proof_of_possession=signature(_DEVICE_KEY, payload),
                administrator_approval=signature(_ADMIN_KEY, payload),
                expected_registry_version=0, now_seconds=100 + 301,
            )
        self.assertEqual(0, self.registry.version)

    def test_expiration_blocks_authorization(self):
        self.enroll(ttl=10, now=1000)
        self.assertTrue(self.registry.authorize(self.device.device_id, self.device.signing_key_id, "sync:read", now_seconds=1005))
        self.assertFalse(self.registry.authorize(self.device.device_id, self.device.signing_key_id, "sync:read", now_seconds=1010))
        self.assertFalse(self.registry.is_trusted(self.device.device_id, self.device.signing_key_id))

    def test_revocation_is_immediate_and_versioned(self):
        self.enroll()
        self.assertEqual(1, self.registry.version)
        self.assertTrue(self.registry.revoke(
            self.device.device_id, self.device.signing_key_id,
            expected_registry_version=1, now_seconds=1_800_000_001,
        ))
        self.assertEqual(2, self.registry.version)
        self.assertFalse(self.registry.is_trusted(self.device.device_id, self.device.signing_key_id))
        self.assertFalse(self.registry.authorize(self.device.device_id, self.device.signing_key_id, "sync:read"))
        self.assertTrue(self.registry.verify_integrity())

    def test_compare_and_swap_rejects_stale_registry_version(self):
        self.enroll()
        with self.assertRaises(RuntimeError):
            self.registry.revoke(
                self.device.device_id, self.device.signing_key_id,
                expected_registry_version=0,
            )
        self.assertTrue(self.registry.is_trusted(self.device.device_id, self.device.signing_key_id))

    def test_registry_survives_restart_and_authenticates_records(self):
        self.enroll()
        self.registry.close()
        self.registry = self.make_registry()
        self.assertTrue(self.registry.verify_integrity())
        self.assertTrue(self.registry.is_trusted(self.device.device_id, self.device.signing_key_id))

    def test_modified_registry_record_fails_closed(self):
        self.enroll()
        self.registry._db.execute(
            "UPDATE trusted_devices SET name='attacker' WHERE device_id=?",
            (self.device.device_id,),
        )
        with self.assertRaises(RuntimeError):
            self.registry.is_trusted(self.device.device_id, self.device.signing_key_id)

    def test_v2_signing_and_ecdh_public_keys_survive_restart_and_are_mac_protected(self):
        signing = ec.generate_private_key(ec.SECP256R1())
        agreement = ec.generate_private_key(ec.SECP256R1())
        def public(key):
            return key.public_key().public_bytes(
                serialization.Encoding.DER,
                serialization.PublicFormat.SubjectPublicKeyInfo,
            )
        peer = FederatedDevice(
            "android-node-01", "Android", public(signing),
            protocol_version=2, key_agreement_public_key=public(agreement),
        )
        challenge = self.registry.create_enrollment_challenge(peer.device_id, now_seconds=1_800_000_000)
        payload = challenge.signed_payload()
        self.registry.enroll(
            peer, challenge_id=challenge.challenge_id,
            proof_of_possession=signature(_DEVICE_KEY, payload),
            administrator_approval=signature(_ADMIN_KEY, payload),
            permissions=("sync:read", "sync:write"),
            expected_registry_version=challenge.registry_version,
            now_seconds=1_800_000_000,
        )
        self.assertEqual(peer, self.registry.get_trusted_device_by_id(peer.device_id))
        self.registry.close()
        self.registry = self.make_registry()
        restored = self.registry.get_trusted_device_by_id(peer.device_id)
        self.assertIsNotNone(restored)
        self.assertEqual(2, restored.protocol_version)
        self.assertEqual(peer.key_agreement_public_key, restored.key_agreement_public_key)
        self.assertTrue(self.registry.verify_integrity())

        self.registry._db.execute(
            "UPDATE trusted_devices SET key_agreement_public_key=? WHERE device_id=?",
            (b"attacker-key", peer.device_id),
        )
        with self.assertRaises(RuntimeError):
            self.registry.get_trusted_device_by_id(peer.device_id)

    def test_legacy_v1_registry_migrates_mac_protected_key_fields(self):
        self.enroll(now=1_800_000_000)
        self.registry.close()
        db = sqlite3.connect(self.path)
        db.execute("ALTER TABLE trusted_devices RENAME TO trusted_devices_v2")
        db.execute("""CREATE TABLE trusted_devices (
            device_id TEXT NOT NULL, key_id TEXT NOT NULL, name TEXT NOT NULL,
            public_key BLOB NOT NULL, state TEXT NOT NULL, permissions_json TEXT NOT NULL,
            created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL,
            record_version INTEGER NOT NULL, mac TEXT NOT NULL,
            PRIMARY KEY(device_id,key_id))""")
        row = db.execute("""SELECT device_id,key_id,name,public_key,state,permissions_json,
            created_at,expires_at,record_version FROM trusted_devices_v2""").fetchone()
        legacy = {
            "device_id": row[0], "key_id": row[1], "name": row[2],
            "public_key": bytes(row[3]).hex(), "state": row[4],
            "permissions": json.loads(row[5]), "created_at": row[6],
            "expires_at": row[7], "record_version": row[8],
        }
        mac = hmac.new(_TEST_KEY, json.dumps(
            legacy, ensure_ascii=False, sort_keys=True, separators=(",", ":")
        ).encode("utf-8"), hashlib.sha256).hexdigest()
        db.execute("INSERT INTO trusted_devices VALUES (?,?,?,?,?,?,?,?,?,?)",
                   (*row, mac))
        db.execute("DROP TABLE trusted_devices_v2")
        db.commit()
        db.close()

        self.registry = self.make_registry()
        migrated = self.registry.get_trusted_device_by_id(self.device.device_id)
        self.assertIsNotNone(migrated)
        self.assertEqual(1, migrated.protocol_version)
        self.assertEqual(b"", migrated.key_agreement_public_key)
        self.assertFalse(self.registry.authorize(
            self.device.device_id, self.device.signing_key_id,
            "sync:write", domain="KNOWLEDGE"
        ))
        self.assertTrue(self.registry.verify_integrity())

    def test_wrong_integrity_key_fails_closed(self):
        self.enroll()
        self.registry.close()
        with self.assertRaises(RuntimeError):
            OrionAuthenticatedTrustRegistry(
                self.path,
                integrity_key_provider=lambda: b"wrong-key-material-which-is-32-bytes",
                verify_device_proof=lambda *_: False,
                verify_admin_approval=lambda *_: False,
            )

    def test_missing_integrity_key_is_rejected(self):
        with self.assertRaises(RuntimeError):
            OrionAuthenticatedTrustRegistry(
                Path(self.temp.name) / "missing.db",
                integrity_key_provider=lambda: b"weak",
                verify_device_proof=lambda *_: False,
                verify_admin_approval=lambda *_: False,
            )


if __name__ == "__main__":
    unittest.main()
