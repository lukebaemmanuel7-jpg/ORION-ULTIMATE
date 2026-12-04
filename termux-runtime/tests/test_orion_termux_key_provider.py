import os
import tempfile
import unittest
from pathlib import Path

from orion_termux_key_provider import TermuxIntegrityKeyProvider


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


if __name__ == "__main__":
    unittest.main()
