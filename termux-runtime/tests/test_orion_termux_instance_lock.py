import tempfile
import unittest
from pathlib import Path

from orion_termux_instance_lock import OrionTermuxInstanceLock


class TermuxInstanceLockTests(unittest.TestCase):
    def test_second_instance_is_rejected_until_first_releases(self):
        with tempfile.TemporaryDirectory() as tmp:
            first = OrionTermuxInstanceLock(tmp)
            try:
                with self.assertRaisesRegex(RuntimeError, "déjà active"):
                    OrionTermuxInstanceLock(tmp)
            finally:
                first.release()
            second = OrionTermuxInstanceLock(tmp)
            self.assertTrue(second.acquired)
            second.release()

    def test_lock_file_is_private_and_retained_after_release(self):
        with tempfile.TemporaryDirectory() as tmp:
            lock = OrionTermuxInstanceLock(tmp)
            path = Path(tmp) / "data" / ".orion-runtime.lock"
            self.assertEqual(0o600, path.stat().st_mode & 0o777)
            lock.release()
            self.assertTrue(path.is_file())
            again = OrionTermuxInstanceLock(tmp)
            again.release()

    def test_symlink_data_directory_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            outside = root / "outside"
            outside.mkdir()
            data = root / "data"
            data.symlink_to(outside, target_is_directory=True)
            with self.assertRaises(ValueError):
                OrionTermuxInstanceLock(root)


if __name__ == "__main__":
    unittest.main()
