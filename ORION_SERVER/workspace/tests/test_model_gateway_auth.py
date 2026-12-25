import os
import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path

from adapters.model_gateway import LocalModelGateway, ModelUnavailable


class LocalModelGatewayAuthTests(unittest.TestCase):
    def test_reads_private_local_qwen_api_key_file(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "qwen.token"
            path.write_text("A" * 43, encoding="ascii")
            if os.name != "nt":
                path.chmod(0o600)
            gateway = LocalModelGateway("http://127.0.0.1:8080", api_key_file=path)
            self.assertEqual(gateway._auth_headers(), {"Authorization": "Bearer " + "A" * 43})

    def test_rejects_open_permissions_and_invalid_keys(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "qwen.token"
            path.write_text("A" * 43, encoding="ascii")
            if os.name != "nt":
                path.chmod(0o644)
                with self.assertRaises(ModelUnavailable):
                    LocalModelGateway("http://127.0.0.1:8080", api_key_file=path)._auth_headers()
                path.chmod(0o600)
            path.write_text("not-a-valid-key", encoding="ascii")
            with self.assertRaises(ModelUnavailable):
                LocalModelGateway("http://127.0.0.1:8080", api_key_file=path)._auth_headers()

    def test_rejects_symlinked_key_file(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            target = root / "target"
            target.write_text("A" * 43, encoding="ascii")
            link = root / "qwen.token"
            link.symlink_to(target)
            with self.assertRaises(ModelUnavailable):
                LocalModelGateway("http://127.0.0.1:8080", api_key_file=link)._auth_headers()

    def test_model_status_reports_local_health_without_leaking_errors(self):
        class Response:
            status = 200
            def __enter__(self): return self
            def __exit__(self, *_args): return False

        gateway = LocalModelGateway("http://127.0.0.1:8080")
        with patch("adapters.model_gateway.build_opener") as opener_factory:
            opener_factory.return_value.open.return_value = Response()
            self.assertEqual(
                gateway.status(),
                {"configured": True, "healthy": True, "status": "healthy"},
            )
        with patch("adapters.model_gateway.build_opener", side_effect=OSError("private detail")):
            self.assertEqual(
                gateway.status(),
                {"configured": True, "healthy": False, "status": "unavailable"},
            )

    def test_static_model_gateway_still_rejects_remote_hosts(self):
        with self.assertRaises(ValueError):
            LocalModelGateway("http://example.com:8080")


if __name__ == "__main__":
    unittest.main()
