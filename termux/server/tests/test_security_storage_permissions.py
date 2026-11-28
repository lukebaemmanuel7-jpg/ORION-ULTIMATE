"""Vérifie les permissions du répertoire de comptes Termux."""
import os
import tempfile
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


if __name__ == "__main__":
    unittest.main()
