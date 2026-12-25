import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from orion_server_cli import load_api_token, normalize_base_url


class OrionServerCliTests(unittest.TestCase):
    def test_client_accepts_only_loopback_urls(self):
        self.assertEqual(
            normalize_base_url("http://127.0.0.1:8004/"),
            "http://127.0.0.1:8004",
        )
        with self.assertRaises(ValueError):
            normalize_base_url("http://192.168.1.10:8004")
        with self.assertRaises(ValueError):
            normalize_base_url("https://127.0.0.1:8004")
        with self.assertRaises(ValueError):
            normalize_base_url("http://localhost:8004")

    def test_token_file_must_be_private_and_regular(self):
        with tempfile.TemporaryDirectory() as directory:
            home = Path(directory)
            secret_dir = home / "secrets"
            secret_dir.mkdir(mode=0o700)
            token_file = secret_dir / "api.token"
            token_file.write_text("A" * 43, encoding="ascii")
            if os.name != "nt":
                token_file.chmod(0o600)
            self.assertEqual(load_api_token(home), "A" * 43)
            if os.name != "nt":
                token_file.chmod(0o644)
                with self.assertRaises(PermissionError):
                    load_api_token(home)

    def test_missing_or_symlinked_token_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            home = Path(directory)
            with self.assertRaises(FileNotFoundError):
                load_api_token(home)
            if hasattr(os, "symlink"):
                secret_dir = home / "secrets"
                secret_dir.mkdir()
                target = home / "target"
                target.write_text("A" * 43, encoding="ascii")
                (secret_dir / "api.token").symlink_to(target)
                with self.assertRaises(FileNotFoundError):
                    load_api_token(home)


if __name__ == "__main__":
    unittest.main()
