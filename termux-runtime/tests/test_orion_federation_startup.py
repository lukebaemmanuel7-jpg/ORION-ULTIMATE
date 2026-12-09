"""Tests for read-only federation startup diagnostics."""
import os
import tempfile
import unittest
from pathlib import Path

from orion_federation_startup import federation_startup_snapshot


class FederationStartupSnapshotTests(unittest.TestCase):
    def _provision_placeholders(self, root: Path, *, root_key: bool = True):
        federation = root / "data/security/federation"
        federation.mkdir(parents=True)
        for directory in (root, root / "data", root / "data/security", federation):
            os.chmod(directory, 0o700)
        manifest = federation / "authority-manifest.json"
        manifest.write_bytes(b'{"placeholder":"not verified"}')
        os.chmod(manifest, 0o600)
        if root_key:
            key = federation / "authority-root-public.pem"
            key.write_bytes(b"placeholder")
            os.chmod(key, 0o600)

    def test_missing_manifest_is_not_provisioned_and_does_not_create_directories(self):
        with tempfile.TemporaryDirectory() as root:
            target = Path(root) / "not-created"
            result = federation_startup_snapshot(
                target, handler_configured=False, verified_manifest_version=None
            )
            self.assertFalse(target.exists())
        self.assertEqual(result["state"], "NOT_PROVISIONED")
        self.assertFalse(result["manifest_present"])
        self.assertTrue(result["diagnostic_only"])

    def test_existing_manifest_is_never_claimed_verified_without_handler(self):
        with tempfile.TemporaryDirectory() as root:
            self._provision_placeholders(Path(root))
            result = federation_startup_snapshot(
                root, handler_configured=False, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "MANIFEST_PRESENT_HANDLER_DISABLED")
        self.assertTrue(result["manifest_present"])
        self.assertEqual("PRESENT_UNVERIFIED", result["root_key_storage"])
        self.assertIsNone(result["verified_manifest_version"])

    def test_manifest_without_root_key_requires_independent_root_provisioning(self):
        with tempfile.TemporaryDirectory() as root:
            self._provision_placeholders(Path(root), root_key=False)
            result = federation_startup_snapshot(
                root, handler_configured=False, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "ROOT_KEY_NOT_PINNED")

    def test_active_requires_configured_handler_verified_version_and_storage(self):
        with tempfile.TemporaryDirectory() as root:
            self._provision_placeholders(Path(root))
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=7
            )
        self.assertEqual(result["state"], "ACTIVE_POLICY_VERIFIED")
        self.assertEqual(result["verified_manifest_version"], 7)
        self.assertEqual(result["activation_requires"], [])
        self.assertFalse(result["signature_rechecked_by_diagnostic"])

    def test_same_size_manifest_replacement_is_detected_against_verified_digest(self):
        import hashlib
        with tempfile.TemporaryDirectory() as root:
            self._provision_placeholders(Path(root))
            manifest = Path(root) / "data/security/federation/authority-manifest.json"
            expected = hashlib.sha256(manifest.read_bytes()).hexdigest()
            manifest.write_bytes(b'{"placeholder":"tampered data"}')
            os.chmod(manifest, 0o600)
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=7,
                verified_manifest_sha256=expected,
            )
        self.assertEqual("MANIFEST_CHANGED_SINCE_VERIFICATION", result["state"])
        self.assertEqual("CHANGED_SINCE_VERIFICATION", result["manifest_digest_state"])

    def test_unchanged_manifest_bytes_match_verified_digest(self):
        import hashlib
        with tempfile.TemporaryDirectory() as root:
            self._provision_placeholders(Path(root))
            manifest = Path(root) / "data/security/federation/authority-manifest.json"
            expected = hashlib.sha256(manifest.read_bytes()).hexdigest()
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=7,
                verified_manifest_sha256=expected,
            )
        self.assertEqual("ACTIVE_POLICY_VERIFIED", result["state"])
        self.assertEqual("MATCHES_VERIFIED_BYTES", result["manifest_digest_state"])

    def test_configured_handler_without_verified_version_is_explicitly_unverified(self):
        with tempfile.TemporaryDirectory() as root:
            self._provision_placeholders(Path(root))
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "HANDLER_CONFIGURED_UNVERIFIED")

    def test_handler_and_version_do_not_override_missing_storage(self):
        with tempfile.TemporaryDirectory() as root:
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=7
            )
        self.assertEqual(result["state"], "NOT_PROVISIONED")

    def test_handler_and_version_do_not_override_invalid_storage(self):
        with tempfile.TemporaryDirectory() as root, tempfile.TemporaryDirectory() as elsewhere:
            data = Path(root) / "data"
            data.mkdir()
            os.chmod(data, 0o700)
            (data / "security").symlink_to(elsewhere)
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=7
            )
        self.assertEqual(result["state"], "STORAGE_INVALID")

    def test_symlinked_federation_directory_is_invalid(self):
        with tempfile.TemporaryDirectory() as root, tempfile.TemporaryDirectory() as elsewhere:
            data = Path(root) / "data"
            data.mkdir()
            os.chmod(data, 0o700)
            security = data / "security"
            security.mkdir()
            os.chmod(security, 0o700)
            (security / "federation").symlink_to(elsewhere)
            result = federation_startup_snapshot(
                root, handler_configured=False, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "STORAGE_INVALID")


if __name__ == "__main__":
    unittest.main()
