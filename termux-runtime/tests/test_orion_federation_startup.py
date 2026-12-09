"""Tests for read-only federation startup diagnostics."""
import os
import tempfile
import unittest
from pathlib import Path

from orion_federation_startup import federation_startup_snapshot


class FederationStartupSnapshotTests(unittest.TestCase):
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
            federation = Path(root) / "data/security/federation"
            federation.mkdir(parents=True)
            os.chmod(Path(root) / "data", 0o700)
            os.chmod(Path(root) / "data/security", 0o700)
            os.chmod(federation, 0o700)
            manifest = federation / "authority-manifest.json"
            manifest.write_bytes(b'{"placeholder":"not verified"}')
            os.chmod(manifest, 0o600)
            root_key = federation / "authority-root-public.pem"
            root_key.write_bytes(b"placeholder")
            os.chmod(root_key, 0o600)
            result = federation_startup_snapshot(
                root, handler_configured=False, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "MANIFEST_PRESENT_HANDLER_DISABLED")
        self.assertTrue(result["manifest_present"])
        self.assertEqual("PRESENT_UNVERIFIED", result["root_key_storage"])
        self.assertIsNone(result["verified_manifest_version"])

    def test_manifest_without_root_key_requires_independent_root_provisioning(self):
        with tempfile.TemporaryDirectory() as root:
            federation = Path(root) / "data/security/federation"
            federation.mkdir(parents=True)
            for directory in (Path(root) / "data", Path(root) / "data/security", federation):
                os.chmod(directory, 0o700)
            manifest = federation / "authority-manifest.json"
            manifest.write_bytes(b"manifest")
            os.chmod(manifest, 0o600)
            result = federation_startup_snapshot(
                root, handler_configured=False, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "ROOT_KEY_NOT_PINNED")

    def test_active_requires_configured_handler_and_verified_version(self):
        with tempfile.TemporaryDirectory() as root:
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=7
            )
        self.assertEqual(result["state"], "ACTIVE_POLICY_VERIFIED")
        self.assertEqual(result["verified_manifest_version"], 7)
        self.assertEqual(result["activation_requires"], [])

    def test_configured_handler_without_verified_version_is_explicitly_unverified(self):
        with tempfile.TemporaryDirectory() as root:
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "HANDLER_CONFIGURED_UNVERIFIED")

    def test_symlinked_federation_directory_is_invalid(self):
        with tempfile.TemporaryDirectory() as root, tempfile.TemporaryDirectory() as elsewhere:
            (Path(root) / "data").mkdir()
            os.chmod(Path(root) / "data", 0o700)
            (Path(root) / "data" / "security").mkdir()
            os.chmod(Path(root) / "data" / "security", 0o700)
            (Path(root) / "data" / "security" / "federation").symlink_to(elsewhere)
            result = federation_startup_snapshot(
                root, handler_configured=False, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "STORAGE_INVALID")


if __name__ == "__main__":
    unittest.main()
