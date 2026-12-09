"""Tests for read-only federation startup diagnostics."""
import tempfile
import unittest
from pathlib import Path

from orion_federation_startup import federation_startup_snapshot


class FederationStartupSnapshotTests(unittest.TestCase):
    def test_missing_manifest_is_not_provisioned(self):
        with tempfile.TemporaryDirectory() as root:
            result = federation_startup_snapshot(
                root, handler_configured=False, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "NOT_PROVISIONED")
        self.assertFalse(result["manifest_present"])
        self.assertTrue(result["diagnostic_only"])

    def test_existing_manifest_is_never_claimed_verified_without_handler(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "data/security/federation/authority-manifest.json"
            path.parent.mkdir(parents=True)
            path.write_bytes(b'{"placeholder":"not verified"}')
            result = federation_startup_snapshot(
                root, handler_configured=False, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "MANIFEST_PRESENT_HANDLER_DISABLED")
        self.assertTrue(result["manifest_present"])
        self.assertIsNone(result["verified_manifest_version"])

    def test_active_requires_configured_handler_and_verified_version(self):
        with tempfile.TemporaryDirectory() as root:
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=7
            )
        self.assertEqual(result["state"], "ACTIVE_POLICY_VERIFIED")
        self.assertEqual(result["verified_manifest_version"], 7)
        self.assertEqual(result["activation_requires"], [])

    def test_configured_handler_without_verified_version_is_not_active(self):
        with tempfile.TemporaryDirectory() as root:
            result = federation_startup_snapshot(
                root, handler_configured=True, verified_manifest_version=None
            )
        self.assertEqual(result["state"], "NOT_PROVISIONED")


if __name__ == "__main__":
    unittest.main()
