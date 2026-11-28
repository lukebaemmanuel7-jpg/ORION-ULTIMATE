"""Vérifie les permissions du répertoire de comptes Termux."""
import os
import tempfile
from concurrent.futures import ThreadPoolExecutor
import unittest
from pathlib import Path
from unittest.mock import patch

from modules.security_gateway import gateway


@unittest.skipUnless(os.name == "posix", "Permissions POSIX requises")
class AuthStoragePermissionTests(unittest.TestCase):
    def test_auth_database_parent_is_private(self):
        with tempfile.TemporaryDirectory() as directory:
            private_dir = Path(directory) / "security"
            database = private_dir / "users.sqlite3"
            with patch.object(gateway, "DB_PATH", database):
                with gateway._db() as db:
                    db.execute("SELECT 1")
            self.assertEqual(private_dir.stat().st_mode & 0o777, 0o700)
            self.assertEqual(database.stat().st_mode & 0o777, 0o600)


    def test_key_directory_and_files_are_private_under_concurrent_first_use(self):
        with tempfile.TemporaryDirectory() as directory:
            private_dir = Path(directory) / "security"
            with patch.object(gateway, "DATA_DIR", private_dir), patch.dict(
                os.environ, {"ORION_DATA_KEY": "", "ORION_TOKEN_SECRET": ""}
            ):
                def load_keys(_):
                    return gateway._data_key(), gateway._signing_key()

                with ThreadPoolExecutor(max_workers=8) as pool:
                    results = list(pool.map(load_keys, range(16)))

            self.assertTrue(all(data == results[0][0] for data, _ in results))
            self.assertTrue(all(signing == results[0][1] for _, signing in results))
            self.assertEqual(private_dir.stat().st_mode & 0o777, 0o700)
            self.assertEqual((private_dir / "data_encryption.key").stat().st_mode & 0o777, 0o600)
            self.assertEqual((private_dir / "token_secret.key").stat().st_mode & 0o777, 0o600)


if __name__ == "__main__":
    unittest.main()
