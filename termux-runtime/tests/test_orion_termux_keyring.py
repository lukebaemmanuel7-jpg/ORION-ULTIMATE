import os
import tempfile
import unittest
from pathlib import Path

from orion_termux_keyring import TermuxPassphraseKeyring


PASSPHRASE = "correct-horse-battery-staple"


class TermuxPassphraseKeyringTests(unittest.TestCase):
    def test_initialize_unlock_resolve_and_lock(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "data" / "sync" / "keyring.json"
            keyring = TermuxPassphraseKeyring(path)
            self.assertEqual(1, keyring.initialize(PASSPHRASE))
            first_key = keyring.resolve_key(1)
            self.assertEqual(32, len(first_key))
            keyring.lock()
            with self.assertRaises(RuntimeError):
                keyring.resolve_key(1)
            reopened = TermuxPassphraseKeyring(path)
            self.assertEqual(1, reopened.unlock(PASSPHRASE))
            self.assertEqual(first_key, reopened.resolve_key(1))
            reopened.lock()

    def test_wrong_passphrase_is_rejected(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "keyring.json"
            keyring = TermuxPassphraseKeyring(path)
            keyring.initialize(PASSPHRASE)
            keyring.lock()
            with self.assertRaisesRegex(ValueError, "incorrecte"):
                keyring.unlock("wrong-passphrase-value")

    def test_rotation_preserves_old_key_versions(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "keyring.json"
            keyring = TermuxPassphraseKeyring(path)
            keyring.initialize(PASSPHRASE)
            old = keyring.resolve_key(1)
            self.assertEqual(2, keyring.rotate())
            new = keyring.resolve_key(2)
            self.assertNotEqual(old, new)
            self.assertEqual(old, keyring.resolve_key(1))
            keyring.lock()
            reopened = TermuxPassphraseKeyring(path)
            reopened.unlock(PASSPHRASE)
            self.assertEqual(old, reopened.resolve_key(1))
            self.assertEqual(new, reopened.resolve_key(2))
            reopened.lock()

    def test_rejects_short_passphrase_and_duplicate_initialization(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "keyring.json"
            keyring = TermuxPassphraseKeyring(path)
            with self.assertRaises(ValueError):
                keyring.initialize("short")
            keyring.initialize(PASSPHRASE)
            with self.assertRaises(FileExistsError):
                keyring.initialize(PASSPHRASE)

    def test_rejects_symlinked_keyring_path(self):
        with tempfile.TemporaryDirectory() as root:
            base = Path(root)
            target = base / "target.json"
            target.write_text("{}")
            link = base / "link.json"
            try:
                link.symlink_to(target)
            except (OSError, NotImplementedError):
                self.skipTest("Symlinks unavailable on this platform.")
            with self.assertRaises(ValueError):
                TermuxPassphraseKeyring(link)

    def test_metadata_never_contains_passphrase_or_derived_key(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "keyring.json"
            keyring = TermuxPassphraseKeyring(path)
            keyring.initialize(PASSPHRASE)
            raw = path.read_bytes()
            self.assertNotIn(PASSPHRASE.encode(), raw)
            self.assertNotIn(keyring.resolve_key(1), raw)
            self.assertEqual(0o600, path.stat().st_mode & 0o777)
            self.assertEqual(0o700, path.parent.stat().st_mode & 0o777)
            keyring.lock()


if __name__ == "__main__":
    unittest.main()
