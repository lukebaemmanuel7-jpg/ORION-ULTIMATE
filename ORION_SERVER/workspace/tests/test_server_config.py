import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from server.config import ServerConfig


class ServerConfigTests(unittest.TestCase):
    def test_non_numeric_loopback_bind_is_rejected(self):
        with patch.dict(os.environ, {"ORION_HOST": "0.0.0.0"}, clear=True):
            with self.assertRaises(ValueError):
                ServerConfig.from_environment()
        with patch.dict(os.environ, {"ORION_HOST": "localhost"}, clear=True):
            with self.assertRaises(ValueError):
                ServerConfig.from_environment()

    def test_static_model_mode_remains_the_default(self):
        with tempfile.TemporaryDirectory() as directory:
            with patch.dict(os.environ, {
                "ORION_HOME": directory,
            }, clear=True):
                config = ServerConfig.from_environment()
        self.assertEqual(config.model_mode, "static")
        self.assertIsNone(config.model_url)
        self.assertEqual(config.port, 8004)
        self.assertEqual(config.bridge_secrets_dir, Path(directory) / "secrets")

    def test_explicit_qwen_api_key_file_is_external_configuration(self):
        with tempfile.TemporaryDirectory() as directory:
            key_path = str(Path(directory) / "private-qwen-token")
            with patch.dict(os.environ, {
                "ORION_HOME": directory,
                "ORION_QWEN_API_KEY_FILE": key_path,
            }, clear=True):
                config = ServerConfig.from_environment()
        self.assertEqual(config.model_api_key_file, Path(key_path))

    def test_bridge_secrets_directory_can_be_shared_explicitly_outside_data(self):
        with tempfile.TemporaryDirectory() as directory:
            secrets_dir = str(Path(directory) / "shared-secrets")
            with patch.dict(os.environ, {
                "ORION_HOME": directory,
                "ORION_BRIDGE_SECRETS_DIR": secrets_dir,
            }, clear=True):
                config = ServerConfig.from_environment()
        self.assertEqual(config.bridge_secrets_dir, Path(secrets_dir))

    def test_ambiguous_legacy_bridge_data_root_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            with patch.dict(os.environ, {
                "ORION_HOME": directory,
                "ORION_BRIDGE_DATA_ROOT": str(Path(directory) / "data"),
            }, clear=True):
                with self.assertRaises(ValueError):
                    ServerConfig.from_environment()


    def test_bridge_secrets_directory_must_remain_outside_data(self):
        with tempfile.TemporaryDirectory() as directory:
            data_dir = Path(directory) / "data"
            secrets_dir = data_dir / "security"
            with patch.dict(os.environ, {
                "ORION_HOME": directory,
                "ORION_DATA_DIR": str(data_dir),
                "ORION_BRIDGE_SECRETS_DIR": str(secrets_dir),
            }, clear=True):
                config = ServerConfig.from_environment()
            with self.assertRaises(ValueError):
                config.prepare()

    def test_adaptive_model_mode_is_explicit(self):
        with tempfile.TemporaryDirectory() as directory:
            with patch.dict(os.environ, {
                "ORION_HOME": directory,
                "ORION_MODEL_MODE": "adaptive",
            }, clear=True):
                config = ServerConfig.from_environment()
        self.assertEqual(config.model_mode, "adaptive")

    def test_ambiguous_static_url_and_adaptive_mode_are_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            with patch.dict(os.environ, {
                "ORION_HOME": directory,
                "ORION_MODEL_MODE": "adaptive",
                "ORION_MODEL_URL": "http://127.0.0.1:8080",
            }, clear=True):
                with self.assertRaises(ValueError):
                    ServerConfig.from_environment()

    def test_unknown_model_mode_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            with patch.dict(os.environ, {
                "ORION_HOME": directory,
                "ORION_MODEL_MODE": "automatic-magic",
            }, clear=True):
                with self.assertRaises(ValueError):
                    ServerConfig.from_environment()


if __name__ == "__main__":
    unittest.main()
