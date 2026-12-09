import hashlib
import os
import tempfile
import unittest
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

from orion_federation_root_verifier import (
    load_p256_root_verifier,
    persist_root_key_once,
    read_signed_manifest_file,
    load_persisted_root_verifier,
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
