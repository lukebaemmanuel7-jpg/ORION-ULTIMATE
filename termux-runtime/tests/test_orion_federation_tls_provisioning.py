import os
import ssl
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import orion_federation_tls_provisioning as tls_provisioning

from cryptography import x509
from cryptography.x509.oid import ExtendedKeyUsageOID

from orion_federation_tls_provisioning import (
    CERTIFICATE_RELATIVE_PATH,
    PRIVATE_KEY_RELATIVE_PATH,
    load_local_tls_server_context,
    provision_local_tls_identity,
    read_local_tls_identity_summary,
)


class FederationTlsProvisioningTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name) / "orion-data"

    def tearDown(self):
        self.temp.cleanup()

    def test_provisions_loopback_leaf_certificate_and_private_key_permissions(self):
        result = provision_local_tls_identity(self.root)
        cert_path = Path(result["certificate_path"])
        key_path = Path(result["private_key_path"])
        self.assertEqual(key_path.stat().st_mode & 0o777, 0o600)
        self.assertEqual(cert_path.stat().st_mode & 0o777, 0o644)
        cert = x509.load_pem_x509_certificate(cert_path.read_bytes())
        san = cert.extensions.get_extension_for_class(x509.SubjectAlternativeName).value
        self.assertEqual(set(san.get_values_for_type(x509.DNSName)), {"localhost"})
        self.assertEqual(
            {str(value) for value in san.get_values_for_type(x509.IPAddress)},
            {"127.0.0.1", "::1"},
        )
        eku = cert.extensions.get_extension_for_class(x509.ExtendedKeyUsage).value
        self.assertIn(ExtendedKeyUsageOID.SERVER_AUTH, eku)
        self.assertEqual(len(result["certificate_sha256"]), 64)


    def test_public_pairing_summary_matches_provisioned_certificate_fingerprint(self):
        provisioned = provision_local_tls_identity(self.root)
        summary = read_local_tls_identity_summary(self.root)
        self.assertEqual(summary["certificate_sha256"], provisioned["certificate_sha256"])
        self.assertEqual(summary["valid_until_utc"], provisioned["valid_until_utc"])
        self.assertNotIn("private_key", summary)

    def test_loads_tls_server_context_with_tls12_minimum(self):
        provision_local_tls_identity(self.root)
        context = load_local_tls_server_context(self.root)
        self.assertEqual(context.protocol, ssl.PROTOCOL_TLS_SERVER)
        self.assertGreaterEqual(context.minimum_version, ssl.TLSVersion.TLSv1_2)

    def test_refuses_implicit_overwrite_or_rotation(self):
        provision_local_tls_identity(self.root)
        with self.assertRaises(FileExistsError):
            provision_local_tls_identity(self.root)

    def test_refuses_symlinked_certificate_directory(self):
        self.root.mkdir(parents=True)
        os.chmod(self.root, 0o700)
        outside = Path(self.temp.name) / "outside"
        outside.mkdir()
        (self.root / "data").symlink_to(outside, target_is_directory=True)
        with self.assertRaises(PermissionError):
            provision_local_tls_identity(self.root)


    def test_refuses_preexisting_data_root_with_open_permissions_without_chmod(self):
        self.root.mkdir(parents=True)
        os.chmod(self.root, 0o755)
        with self.assertRaises(PermissionError):
            provision_local_tls_identity(self.root)
        self.assertEqual(self.root.stat().st_mode & 0o777, 0o755)

    def test_refuses_preexisting_intermediate_directory_with_open_permissions(self):
        self.root.mkdir(parents=True)
        os.chmod(self.root, 0o700)
        data = self.root / "data"
        data.mkdir(mode=0o700)
        os.chmod(data, 0o755)
        with self.assertRaises(PermissionError):
            provision_local_tls_identity(self.root)
        self.assertEqual(data.stat().st_mode & 0o777, 0o755)

    def test_refuses_certificate_directory_with_group_or_world_access(self):
        provision_local_tls_identity(self.root)
        directory = self.root / "data" / "security" / "federation"
        os.chmod(directory, 0o750)
        with self.assertRaises(PermissionError):
            load_local_tls_server_context(self.root)

    def test_refuses_certificate_symlink(self):
        result = provision_local_tls_identity(self.root)
        cert_path = Path(result["certificate_path"])
        real_cert = self.root / "real-cert.pem"
        cert_path.rename(real_cert)
        cert_path.symlink_to(real_cert)
        with self.assertRaises(PermissionError):
            load_local_tls_server_context(self.root)

    def test_refuses_private_key_with_group_or_world_permissions(self):
        result = provision_local_tls_identity(self.root)
        key_path = Path(result["private_key_path"])
        os.chmod(key_path, 0o640)
        with self.assertRaises(PermissionError):
            load_local_tls_server_context(self.root)


    def test_exclusive_publication_refuses_existing_destination_without_modifying_it(self):
        source = self.root / "prepared.pem"
        destination = self.root / "existing.pem"
        self.root.mkdir(parents=True, exist_ok=True)
        source.write_bytes(b"new secret")
        destination.write_bytes(b"original")

        with self.assertRaises(FileExistsError):
            tls_provisioning._publish_exclusive(source, destination, 0o600)

        self.assertEqual(destination.read_bytes(), b"original")
        self.assertEqual(destination.stat().st_mode & 0o777, 0o644)

    def test_failed_certificate_publication_rolls_back_private_key(self):
        original_publish = tls_provisioning._publish_exclusive

        def fail_certificate(source, destination, mode):
            if destination.name == CERTIFICATE_RELATIVE_PATH.name:
                raise OSError("simulated certificate publication failure")
            return original_publish(source, destination, mode)

        with patch.object(tls_provisioning, "_publish_exclusive", side_effect=fail_certificate):
            with self.assertRaisesRegex(OSError, "simulated certificate publication failure"):
                provision_local_tls_identity(self.root)

        directory = self.root / "data" / "security" / "federation"
        self.assertFalse((directory / PRIVATE_KEY_RELATIVE_PATH.name).exists())
        self.assertFalse((directory / CERTIFICATE_RELATIVE_PATH.name).exists())
        self.assertEqual(list(directory.iterdir()), [])


if __name__ == "__main__":
    unittest.main()
