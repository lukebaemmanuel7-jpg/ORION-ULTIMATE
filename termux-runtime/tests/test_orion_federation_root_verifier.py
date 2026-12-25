import base64
import hashlib
import json
import os
import tempfile
import unittest
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

from orion_federation import FederatedDevice
from orion_federation_authority_policy import OrionFederationAuthorityManifestStore
from orion_federation_root_verifier import (
    load_p256_root_verifier,
    persist_root_key_once,
    read_signed_manifest_file,
    load_persisted_root_verifier,
    load_persisted_root_public_key_x509,
)


class FederationRootVerifierTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.private = ec.generate_private_key(ec.SECP256R1())
        self.pem = self.private.public_key().public_bytes(
            serialization.Encoding.PEM,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        self.key_path = self.root / "root.pem"
        self.key_path.write_bytes(self.pem)
        self.key_path.chmod(0o600)
        der = self.private.public_key().public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        self.fingerprint = hashlib.sha256(der).hexdigest()

    def test_verifies_signature_only_with_out_of_band_fingerprint(self):
        verify, canonical_pem, fingerprint = load_p256_root_verifier(
            self.key_path, self.fingerprint
        )
        payload = b"ORION authority manifest test"
        signature = self.private.sign(payload, ec.ECDSA(hashes.SHA256()))
        self.assertTrue(verify(payload, signature))
        self.assertFalse(verify(payload + b"!", signature))
        self.assertEqual(canonical_pem, self.pem)
        self.assertEqual(fingerprint, self.fingerprint)

    def test_rejects_wrong_fingerprint_and_non_p256_key(self):
        with self.assertRaises(PermissionError):
            load_p256_root_verifier(self.key_path, "0" * 64)
        other = ec.generate_private_key(ec.SECP384R1())
        self.key_path.write_bytes(other.public_key().public_bytes(
            serialization.Encoding.PEM,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        ))
        self.key_path.chmod(0o600)
        with self.assertRaises(ValueError):
            load_p256_root_verifier(
                self.key_path,
                hashlib.sha256(other.public_key().public_bytes(
                    serialization.Encoding.DER,
                    serialization.PublicFormat.SubjectPublicKeyInfo,
                )).hexdigest(),
            )

    def test_persist_root_key_rejects_mismatched_fingerprint_without_poisoning_storage(self):
        data_root = self.root / "ORION_DATA"
        with self.assertRaises(PermissionError):
            persist_root_key_once(data_root, self.pem, "0" * 64)
        target = data_root / "data" / "security" / "federation" / "authority-root-public.pem"
        self.assertFalse(target.exists())
        self.assertEqual(persist_root_key_once(data_root, self.pem, self.fingerprint), target)

    def test_persist_root_key_rejects_non_p256_key_before_writing(self):
        data_root = self.root / "ORION_DATA"
        other = ec.generate_private_key(ec.SECP384R1()).public_key()
        other_pem = other.public_bytes(
            serialization.Encoding.PEM,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        other_der = other.public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        with self.assertRaises(ValueError):
            persist_root_key_once(data_root, other_pem, hashlib.sha256(other_der).hexdigest())
        target = data_root / "data" / "security" / "federation" / "authority-root-public.pem"
        self.assertFalse(target.exists())

    def test_root_key_is_write_once(self):
        data_root = self.root / "ORION_DATA"
        stored = persist_root_key_once(data_root, self.pem, self.fingerprint)
        self.assertEqual(stored.read_bytes(), self.pem)
        self.assertEqual(stored.stat().st_mode & 0o777, 0o600)
        self.assertEqual(persist_root_key_once(data_root, self.pem, self.fingerprint), stored)
        replacement = ec.generate_private_key(ec.SECP256R1()).public_key().public_bytes(
            serialization.Encoding.PEM,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        with self.assertRaises(PermissionError):
            persist_root_key_once(data_root, replacement, "1" * 64)

    def test_real_p256_root_signature_installs_monotonic_manifest(self):
        verify, _pem, _fingerprint = load_p256_root_verifier(
            self.key_path, self.fingerprint
        )
        admin_key = ec.generate_private_key(ec.SECP256R1()).public_key().public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        device = FederatedDevice("orion-admin-0001", "ORION Admin", admin_key)
        payload = {
            "schema_version": 2,
            "manifest_version": 1,
            "issued_at": 1_800_000_000,
            "authorities": [{
                "device_id": device.device_id,
                "signing_key_id": device.signing_key_id,
                "public_key_sha256": hashlib.sha256(device.signing_public_key).hexdigest(),
                "capabilities": ["federation:revoke"],
                "not_before": 1_799_999_000,
                "expires_at": 1_800_100_000,
            }],
        }
        canonical = json.dumps(
            payload, ensure_ascii=False, sort_keys=True,
            separators=(",", ":"), allow_nan=False,
        ).encode("utf-8")
        signature = self.private.sign(canonical, ec.ECDSA(hashes.SHA256()))
        raw = json.dumps({
            "payload": payload,
            "signature_base64": base64.b64encode(signature).decode("ascii"),
        }, sort_keys=True, separators=(",", ":")).encode("utf-8")
        with tempfile.TemporaryDirectory() as directory:
            store = OrionFederationAuthorityManifestStore(
                Path(directory) / "security" / "authority-manifest.json"
            )
            policy = store.install(raw, verify_root_signature=verify,
                                   now_seconds=lambda: 1_800_000_000)
            self.assertEqual(policy.manifest_version, 1)
            self.assertTrue(policy.verify_revocation_issuer(device))

    def test_persisted_root_requires_the_out_of_band_fingerprint(self):
        data_root = self.root / "ORION_DATA"
        persist_root_key_once(data_root, self.pem, self.fingerprint)
        verifier, fingerprint = load_persisted_root_verifier(data_root, self.fingerprint)
        payload = b"persisted-root-check"
        signature = self.private.sign(payload, ec.ECDSA(hashes.SHA256()))
        self.assertTrue(verifier(payload, signature))
        self.assertEqual(fingerprint, self.fingerprint)
        with self.assertRaises(PermissionError):
            load_persisted_root_verifier(data_root, "f" * 64)

    def test_persisted_root_der_export_and_signed_manifest_readback(self):
        data_root = self.root / "ORION_DATA"
        persist_root_key_once(data_root, self.pem, self.fingerprint)
        self.assertEqual(
            load_persisted_root_public_key_x509(data_root),
            self.private.public_key().public_bytes(
                serialization.Encoding.DER,
                serialization.PublicFormat.SubjectPublicKeyInfo,
            ),
        )
        from orion_federation import FederatedDevice
        from orion_federation_authority_policy import OrionFederationAuthorityManifestStore
        admin_private = ec.generate_private_key(ec.SECP256R1())
        admin_public = admin_private.public_key().public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        admin = FederatedDevice("orion-admin-0001", "ORION Admin", admin_public)
        payload = {
            "schema_version": 2, "manifest_version": 1, "issued_at": 1_800_000_000,
            "authorities": [{
                "device_id": admin.device_id,
                "signing_key_id": admin.signing_key_id,
                "public_key_sha256": hashlib.sha256(admin.signing_public_key).hexdigest(),
                "capabilities": ["federation:revoke"],
                "not_before": 1_799_999_000, "expires_at": 1_800_100_000,
            }],
        }
        canonical = json.dumps(payload, ensure_ascii=False, sort_keys=True,
                               separators=(",", ":"), allow_nan=False).encode("utf-8")
        signature = self.private.sign(canonical, ec.ECDSA(hashes.SHA256()))
        raw = json.dumps({
            "payload": payload,
            "signature_base64": base64.b64encode(signature).decode("ascii"),
        }, sort_keys=True, separators=(",", ":")).encode("utf-8")
        verify, _pem, _fingerprint = load_p256_root_verifier(self.key_path, self.fingerprint)
        store = OrionFederationAuthorityManifestStore(
            data_root / "data" / "security" / "federation" / "authority-manifest.json"
        )
        store.install(raw, verify_root_signature=verify,
                      now_seconds=lambda: 1_800_000_000)
        self.assertEqual(store.read_raw(), raw)

    def test_runtime_bundle_exports_public_root_and_exact_signed_manifest(self):
        from orion_termux_runtime import OrionTermuxRuntime
        from orion_core import OrionCore

        data_root = self.root / "ORION_DATA"
        persist_root_key_once(data_root, self.pem, self.fingerprint)

        admin_private = ec.generate_private_key(ec.SECP256R1())
        admin_public = admin_private.public_key().public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        admin = FederatedDevice(
            "orion-admin-0001",
            "ORION Admin",
            admin_public,
        )

        payload = {
            "schema_version": 2,
            "manifest_version": 9,
            "issued_at": 1_800_000_000,
            "authorities": [{
                "device_id": admin.device_id,
                "signing_key_id": admin.signing_key_id,
                "public_key_sha256": hashlib.sha256(
                    admin.signing_public_key
                ).hexdigest(),
                "capabilities": ["federation:revoke"],
                "not_before": 1_799_999_000,
                "expires_at": 1_800_100_000,
            }],
        }

        canonical = json.dumps(
            payload,
            ensure_ascii=False,
            sort_keys=True,
            separators=(",", ":"),
            allow_nan=False,
        ).encode("utf-8")

        signature = self.private.sign(
            canonical,
            ec.ECDSA(hashes.SHA256()),
        )

        raw = json.dumps({
            "payload": payload,
            "signature_base64": base64.b64encode(
                signature
            ).decode("ascii"),
        }, sort_keys=True, separators=(",", ":")).encode("utf-8")

        verify, _pem, _fingerprint = load_p256_root_verifier(
            self.key_path,
            self.fingerprint,
        )

        store = OrionFederationAuthorityManifestStore(
            data_root / "data" / "security" / "federation"
            / "authority-manifest.json"
        )
        store.install(
            raw,
            verify_root_signature=verify,
            now_seconds=lambda: 1_800_000_000,
        )

        # Runtime minimal avec un véritable CORE.
        runtime = object.__new__(OrionTermuxRuntime)
        runtime.data_root = data_root
        runtime.core = OrionCore(object())

        # Enregistrement de la route officielle.
        route_name, heavy, handler = (
            OrionTermuxRuntime
            .federation_authority_manifest_bundle
            .__orion_core_route__
        )

        runtime.core.register_route(
            route_name,
            handler.__get__(runtime, OrionTermuxRuntime),
            heavy=heavy,
        )

        bundle = runtime.federation_authority_manifest_bundle()

        self.assertEqual(
            "ORION-AUTHORITY-MANIFEST-BUNDLE-V1",
            bundle["protocol"],
        )
        self.assertEqual(
            self.fingerprint,
            bundle["root_fingerprint_sha256"],
        )
        self.assertEqual(
            base64.b64decode(bundle["signed_manifest_base64"]),
            raw,
        )
        self.assertEqual(
            base64.b64decode(bundle["root_public_key_x509_base64"]),
            self.private.public_key().public_bytes(
                serialization.Encoding.DER,
                serialization.PublicFormat.SubjectPublicKeyInfo,
            ),
        )

        core_status = runtime.core.status()
        self.assertEqual(1, core_status["route_calls"][route_name])
        self.assertEqual(0, core_status["route_failures"][route_name])

    def test_root_and_manifest_symlinks_are_rejected(self):
        linked_key = self.root / "linked-root.pem"
        linked_key.symlink_to(self.key_path)
        with self.assertRaises(PermissionError):
            load_p256_root_verifier(linked_key, self.fingerprint)
        manifest = self.root / "manifest.json"
        manifest_target = self.root / "target.json"
        manifest_target.write_bytes(b'{"payload":{}}')
        manifest_target.chmod(0o600)
        manifest.symlink_to(manifest_target)
        with self.assertRaises(PermissionError):
            read_signed_manifest_file(manifest)

    def test_manifest_file_is_bounded_and_owner_only(self):
        manifest = self.root / "manifest.json"
        manifest.write_bytes(b'{"payload":{}}')
        manifest.chmod(0o600)
        self.assertEqual(read_signed_manifest_file(manifest), b'{"payload":{}}')
        manifest.chmod(0o644)
        with self.assertRaises(PermissionError):
            read_signed_manifest_file(manifest)


if __name__ == "__main__":
    unittest.main()
