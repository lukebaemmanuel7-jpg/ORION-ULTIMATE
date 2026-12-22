import os
import tempfile
import unittest
from pathlib import Path

from orion_termux_key_provider import TermuxIntegrityKeyProvider, TermuxSoftwareKeyProvider


class TermuxIntegrityKeyProviderTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.home = Path(self.temp.name)
        os.chmod(self.home, 0o700)
        self.path = self.home / ".orion" / "trust-integrity.key"
        self.path.parent.mkdir(mode=0o700)

    def tearDown(self):
        self.temp.cleanup()

    def test_creates_persistent_32_byte_key_with_private_permissions(self):
        provider = TermuxIntegrityKeyProvider(self.path)
        first = provider()
        second = provider()
        self.assertEqual(32, len(first))
        self.assertEqual(first, second)
        self.assertEqual(0o600, self.path.stat().st_mode & 0o777)

    def test_rejects_insecure_key_file_permissions(self):
        self.path.write_bytes(b"x" * 32)
        os.chmod(self.path, 0o644)
        with self.assertRaises(RuntimeError):
            TermuxIntegrityKeyProvider(self.path)()

    def test_rejects_wrong_key_length_without_regenerating(self):
        self.path.write_bytes(b"short")
        os.chmod(self.path, 0o600)
        with self.assertRaises(RuntimeError):
            TermuxIntegrityKeyProvider(self.path)()
        self.assertEqual(b"short", self.path.read_bytes())

    def test_rejects_symlink_key_path(self):
        target = self.home / "target"
        target.write_bytes(b"x" * 32)
        os.chmod(target, 0o600)
        self.path.symlink_to(target)
        with self.assertRaises(RuntimeError):
            TermuxIntegrityKeyProvider(self.path)()

    def test_rejects_group_or_world_accessible_parent(self):
        os.chmod(self.path.parent, 0o755)
        with self.assertRaises(RuntimeError):
            TermuxIntegrityKeyProvider(self.path)()

    def test_software_keys_are_separated_by_purpose_and_version(self):
        provider = TermuxSoftwareKeyProvider(self.path.parent)
        integrity = provider.get_key("integrity")
        encryption = provider.get_key("encryption")
        next_version = provider.get_key("encryption", version=2)
        self.assertEqual(32, len(integrity))
        self.assertEqual(32, len(encryption))
        self.assertNotEqual(integrity, encryption)
        self.assertNotEqual(encryption, next_version)
        self.assertEqual(encryption, provider.get_key("encryption"))

    def test_software_provider_refuses_signing_keys(self):
        provider = TermuxSoftwareKeyProvider(self.path.parent)
        with self.assertRaises(ValueError):
            provider.get_key("signing")

    def test_software_provider_rejects_symlink_directory(self):
        real = self.home / "real-private"
        real.mkdir(mode=0o700)
        alias = self.home / "alias-private"
        alias.symlink_to(real, target_is_directory=True)
        with self.assertRaises(RuntimeError):
            TermuxSoftwareKeyProvider(alias).get_key("integrity")

    def test_rejects_invalid_key_versions_and_identifiers(self):
        provider = TermuxSoftwareKeyProvider(self.path.parent)
        with self.assertRaises(ValueError):
            provider.get_key("integrity", version=0)
        with self.assertRaises(ValueError):
            provider.get_key("integrity", key_id="../escape")


if __name__ == "__main__":
    unittest.main()
