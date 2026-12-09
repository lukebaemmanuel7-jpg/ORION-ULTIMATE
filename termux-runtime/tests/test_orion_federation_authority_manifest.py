import base64
import hashlib
import json
import os
import tempfile
import unittest

from orion_federation import FederatedDevice
from orion_federation_authority_policy import (
    AUTHORITY_REVOCATION,
    MAX_AUTHORITY_MANIFEST_BYTES,
    decode_signed_authority_manifest,
    OrionFederationAuthorityManifestStore,
)


class SignedAuthorityManifestTests(unittest.TestCase):
    def setUp(self):
        self.now = 1_800_000_000
        self.device = FederatedDevice(
            "orion-admin-0001", "Administrator", b"\\x01" * 65
        )
        self.entry = {
            "device_id": self.device.device_id,
            "signing_key_id": self.device.signing_key_id,
            "public_key_sha256": hashlib.sha256(
                self.device.signing_public_key
            ).hexdigest(),
            "capabilities": [AUTHORITY_REVOCATION],
            "not_before": self.now - 10,
            "expires_at": self.now + 100,
        }
        self.payload = {"schema_version": 1, "authorities": [self.entry]}
        self.canonical = json.dumps(
            self.payload, ensure_ascii=False, sort_keys=True,
            separators=(",", ":"), allow_nan=False,
        ).encode("utf-8")
        self.signature = b"R" * 64

    def encode(self, payload=None, signature=None):
        return json.dumps({
            "payload": self.payload if payload is None else payload,
            "signature_base64": base64.b64encode(
                self.signature if signature is None else signature
            ).decode("ascii"),
        }, sort_keys=True, separators=(",", ":")).encode("utf-8")

    def decode(self, raw=None, *, verified=True):
        return decode_signed_authority_manifest(
            self.encode() if raw is None else raw,
            verify_root_signature=lambda payload, signature: (
                verified and payload == self.canonical and signature == self.signature
            ),
            now_seconds=lambda: self.now,
        )

    def versioned_manifest(self, version, issued_at=None):
        payload = {
            "schema_version": 2,
            "manifest_version": version,
            "issued_at": self.now if issued_at is None else issued_at,
            "authorities": [self.entry],
        }
        canonical = json.dumps(
            payload, ensure_ascii=False, sort_keys=True,
            separators=(",", ":"), allow_nan=False,
        ).encode("utf-8")
        raw = json.dumps({
            "payload": payload,
            "signature_base64": base64.b64encode(self.signature).decode("ascii"),
        }, sort_keys=True, separators=(",", ":")).encode("utf-8")
        verifier = lambda data, signature: data == canonical and signature == self.signature
        return raw, verifier

    def test_persistent_manifest_survives_reload_and_rejects_rollback(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "security", "authority-manifest.json")
            store = OrionFederationAuthorityManifestStore(path)
            raw_v2, verifier = self.versioned_manifest(2)
            policy = store.install(raw_v2, verify_root_signature=verifier,
                                   now_seconds=lambda: self.now)
            self.assertEqual(2, policy.manifest_version)
            restored = OrionFederationAuthorityManifestStore(path).load(
                verify_root_signature=verifier, now_seconds=lambda: self.now
            )
            self.assertEqual(2, restored.manifest_version)
            self.assertTrue(restored.verify_revocation_issuer(self.device))
            raw_v1, verifier_v1 = self.versioned_manifest(1)
            with self.assertRaises(PermissionError):
                store.install(raw_v1, verify_root_signature=verifier_v1,
                              now_seconds=lambda: self.now)
            self.assertEqual(2, store.load(
                verify_root_signature=verifier, now_seconds=lambda: self.now
            ).manifest_version)

    def test_persistent_manifest_rejects_same_version_and_future_issued_at(self):
        with tempfile.TemporaryDirectory() as directory:
            store = OrionFederationAuthorityManifestStore(
                os.path.join(directory, "authority-manifest.json")
            )
            raw, verifier = self.versioned_manifest(4)
            store.install(raw, verify_root_signature=verifier,
                          now_seconds=lambda: self.now)
            with self.assertRaises(PermissionError):
                store.install(raw, verify_root_signature=verifier,
                              now_seconds=lambda: self.now)
            future_raw, future_verifier = self.versioned_manifest(5, self.now + 600)
            with self.assertRaises(ValueError):
                store.install(future_raw, verify_root_signature=future_verifier,
                              now_seconds=lambda: self.now)

    def test_manifest_rejects_boolean_schema_version(self):
        payload = {"schema_version": True, "authorities": [self.entry]}
        canonical = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode()
        raw = json.dumps({
            "payload": payload,
            "signature_base64": base64.b64encode(self.signature).decode("ascii"),
        }).encode()
        with self.assertRaises(ValueError):
            decode_signed_authority_manifest(
                raw, verify_root_signature=lambda data, sig: data == canonical and sig == self.signature,
                now_seconds=lambda: self.now,
            )

    def test_persistent_manifest_rejects_symlinked_state(self):
        with tempfile.TemporaryDirectory() as directory:
            target = os.path.join(directory, "target.json")
            with open(target, "wb") as stream:
                stream.write(b"not a manifest")
            os.chmod(target, 0o600)
            path = os.path.join(directory, "authority-manifest.json")
            os.symlink(target, path)
            store = OrionFederationAuthorityManifestStore(path)
            with self.assertRaises(PermissionError):
                store.load(verify_root_signature=lambda _data, _sig: True,
                           now_seconds=lambda: self.now)

    def test_persistent_manifest_rejects_legacy_non_monotonic_schema(self):
        with tempfile.TemporaryDirectory() as directory:
            store = OrionFederationAuthorityManifestStore(
                os.path.join(directory, "authority-manifest.json")
            )
            with self.assertRaises(ValueError):
                store.install(self.encode(), verify_root_signature=lambda _data, _sig: True,
                              now_seconds=lambda: self.now)

    def test_valid_root_signed_manifest_authorizes_exact_key(self):
        policy = self.decode()
        self.assertTrue(policy.verify_revocation_issuer(self.device))
        self.assertEqual(policy.authority_device_ids, (self.device.device_id,))

    def test_invalid_root_signature_fails_closed(self):
        with self.assertRaises(PermissionError):
            self.decode(verified=False)

    def test_manifest_rejects_duplicate_json_keys(self):
        raw = (
            b'{"payload":{"schema_version":1,"authorities":[]},'
            b'"payload":{"schema_version":1,"authorities":[]},'
            b'"signature_base64":"' + base64.b64encode(self.signature) + b'"}'
        )
        with self.assertRaises(ValueError):
            self.decode(raw)

    def test_unknown_envelope_and_payload_fields_are_rejected(self):
        payload = dict(self.payload, unexpected=True)
        with self.assertRaises(ValueError):
            self.decode(self.encode(payload))
        raw = json.dumps({
            "payload": self.payload,
            "signature_base64": base64.b64encode(self.signature).decode("ascii"),
            "root_key": "must-not-be-self-declared",
        }).encode()
        with self.assertRaises(ValueError):
            self.decode(raw)

    def test_expired_manifest_authority_is_denied(self):
        expired = dict(self.entry, expires_at=self.now)
        payload = {"schema_version": 1, "authorities": [expired]}
        canonical = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode()
        raw = json.dumps({
            "payload": payload,
            "signature_base64": base64.b64encode(self.signature).decode("ascii"),
        }).encode()
        policy = decode_signed_authority_manifest(
            raw, verify_root_signature=lambda data, sig: data == canonical and sig == self.signature,
            now_seconds=lambda: self.now,
        )
        self.assertFalse(policy.verify_revocation_issuer(self.device))

    def test_oversized_manifest_is_rejected_before_verification(self):
        with self.assertRaises(ValueError):
            decode_signed_authority_manifest(
                b" " * (MAX_AUTHORITY_MANIFEST_BYTES + 1),
                verify_root_signature=lambda _data, _sig: True,
                now_seconds=lambda: self.now,
            )

    def test_invalid_signature_encoding_is_rejected(self):
        raw = json.dumps({
            "payload": self.payload, "signature_base64": "not base64!",
        }).encode()
        with self.assertRaises(ValueError):
            self.decode(raw)

    def test_noncanonical_base64_signature_is_rejected(self):
        raw = json.dumps({
            "payload": self.payload,
            "signature_base64": base64.b64encode(self.signature).decode("ascii").rstrip("="),
        }).encode()
        with self.assertRaises(ValueError):
            self.decode(raw)

    def test_duplicate_capability_entries_are_rejected(self):
        duplicate = dict(self.entry, capabilities=[AUTHORITY_REVOCATION, AUTHORITY_REVOCATION])
        payload = {"schema_version": 1, "authorities": [duplicate]}
        canonical = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode()
        raw = json.dumps({
            "payload": payload,
            "signature_base64": base64.b64encode(self.signature).decode("ascii"),
        }).encode()
        with self.assertRaises(ValueError):
            decode_signed_authority_manifest(
                raw, verify_root_signature=lambda data, sig: data == canonical and sig == self.signature,
                now_seconds=lambda: self.now,
            )


if __name__ == "__main__":
    unittest.main()
